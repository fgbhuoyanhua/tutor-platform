import { getRealtimeTicket, type RealtimeEvent } from '@tutor-platform/frontend-common';

export type { RealtimeEvent } from '@tutor-platform/frontend-common';

/**
 * Web 端实时消息客户端（单例，浏览器原生 WebSocket，不新增任何运行时依赖）。
 *
 * 职责：
 * - 登录后取一次性票据并连接同源 /ws/realtime；每次重连都重新取票（票据一次性，不能复用）
 * - 心跳：每 25 秒发送 {"type":"ping"}，服务端回 pong 并复核账号状态；长时间无 pong 主动断开重连
 * - 断线退避重连（1s→2s→4s…最大 30s，带抖动），连不上时由页面自动回退到原有轮询
 * - 向布局/消息中心暴露事件与连接状态订阅，所有订阅均可注销，避免重复刷新
 */
export type RealtimeStatus = 'idle' | 'connecting' | 'connected' | 'reconnecting' | 'disconnected';
export type RealtimeEventListener = (event: RealtimeEvent) => void;
export type RealtimeStatusListener = (status: RealtimeStatus) => void;

const HEARTBEAT_INTERVAL_MS = 25000;
const HEARTBEAT_TIMEOUT_MS = 75000;
const CONNECT_TIMEOUT_MS = 10000;
const RECONNECT_BASE_MS = 1000;
const RECONNECT_MAX_MS = 30000;

class RealtimeClient {
  private socket: WebSocket | null = null;
  private running = false;
  private everConnected = false;
  private attempt = 0;
  private seq = 0;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private heartbeatTimer: ReturnType<typeof setInterval> | null = null;
  private readyTimer: ReturnType<typeof setTimeout> | null = null;
  private lastPongAt = 0;
  private status: RealtimeStatus = 'idle';
  private eventListeners = new Set<RealtimeEventListener>();
  private statusListeners = new Set<RealtimeStatusListener>();

  /** 登录后启动（幂等，重复调用不会重复建连） */
  start(): void {
    if (this.running) return;
    if (typeof WebSocket === 'undefined') {
      // 浏览器不支持 WebSocket：直接回退轮询，不重试、不弹错
      this.setStatus('disconnected');
      return;
    }
    this.running = true;
    this.everConnected = false;
    this.attempt = 0;
    this.setStatus('connecting');
    this.connect();
  }

  /** 退出登录 / token 清空 / 布局卸载时调用：关闭连接并清理定时器 */
  stop(): void {
    this.running = false;
    this.seq += 1;
    this.clearReconnectTimer();
    this.stopHeartbeat();
    this.closeSocket();
    this.setStatus('idle');
  }

  getStatus(): RealtimeStatus {
    return this.status;
  }

  onEvent(listener: RealtimeEventListener): () => void {
    this.eventListeners.add(listener);
    return () => {
      this.eventListeners.delete(listener);
    };
  }

  onStatus(listener: RealtimeStatusListener): () => void {
    this.statusListeners.add(listener);
    // 订阅时立即同步当前状态，避免组件挂载晚于连接建立时漏掉状态
    try {
      listener(this.status);
    } catch {
      /* 监听器异常不影响客户端 */
    }
    return () => {
      this.statusListeners.delete(listener);
    };
  }

  private connect(): void {
    if (!this.running) return;
    this.clearReconnectTimer();
    this.stopHeartbeat();
    this.closeSocket();
    const seq = ++this.seq;
    getRealtimeTicket()
      .then((res) => {
        if (!this.running || seq !== this.seq) return;
        if (!res || !res.ticket) {
          this.scheduleReconnect();
          return;
        }
        this.openSocket(res.ticket, seq);
      })
      .catch((err: unknown) => {
        if (!this.running || seq !== this.seq) return;
        const code = (err as { code?: number } | null)?.code;
        // 登录失效/账号禁用：停止重试，由既有请求拦截器与页面鉴权流程处理
        if (code === 401 || code === 403) {
          this.running = false;
          this.setStatus('disconnected');
          return;
        }
        this.scheduleReconnect();
      });
  }

  private openSocket(ticket: string, seq: number): void {
    const proto = window.location.protocol === 'https:' ? 'wss' : 'ws';
    const url = `${proto}://${window.location.host}/ws/realtime?ticket=${encodeURIComponent(ticket)}`;
    let ws: WebSocket;
    try {
      ws = new WebSocket(url);
    } catch {
      this.scheduleReconnect();
      return;
    }
    this.socket = ws;
    this.lastPongAt = Date.now();
    this.clearReadyTimer();
    this.readyTimer = setTimeout(() => {
      this.readyTimer = null;
      if (this.socket === ws && this.status !== 'connected') {
        // 握手/ready 超时：主动关闭进入退避重连，避免停在 CONNECTING 假连接
        try {
          ws.close();
        } catch {
          /* 忽略关闭异常 */
        }
      }
    }, CONNECT_TIMEOUT_MS);

    ws.onmessage = (ev) => {
      if (seq !== this.seq || ws !== this.socket) return;
      let event: RealtimeEvent;
      try {
        event = JSON.parse(String(ev.data)) as RealtimeEvent;
      } catch {
        return;
      }
      if (!event || typeof event !== 'object' || typeof (event as { type?: unknown }).type !== 'string') {
        return;
      }
      if (event.type === 'ready') {
        this.clearReadyTimer();
        this.attempt = 0;
        this.everConnected = true;
        this.lastPongAt = Date.now();
        this.setStatus('connected');
        this.startHeartbeat();
        this.emit(event);
        return;
      }
      if (event.type === 'pong') {
        this.lastPongAt = Date.now();
        return;
      }
      this.emit(event);
    };
    ws.onclose = (ev) => {
      if (seq !== this.seq || ws !== this.socket) return;
      this.socket = null;
      this.clearReadyTimer();
      this.stopHeartbeat();
      if (!this.running) return;
      if (ev && ev.code === 4001) {
        // 服务端判定账号状态/tokenVersion 失效：停止重连，等待页面既有鉴权流程处理
        this.running = false;
        this.setStatus('disconnected');
        return;
      }
      this.scheduleReconnect();
    };
    ws.onerror = () => {
      // 连接错误后浏览器会触发 onclose，由 onclose 统一走退避重连
    };
  }

  private scheduleReconnect(): void {
    if (!this.running) return;
    this.closeSocket();
    this.stopHeartbeat();
    this.setStatus('reconnecting');
    const base = Math.min(RECONNECT_MAX_MS, RECONNECT_BASE_MS * Math.pow(2, this.attempt));
    this.attempt += 1;
    const jittered = Math.round(base * (0.8 + Math.random() * 0.4));
    const delay = Math.min(RECONNECT_MAX_MS, Math.max(RECONNECT_BASE_MS, jittered));
    this.clearReconnectTimer();
    this.reconnectTimer = setTimeout(() => {
      this.reconnectTimer = null;
      this.connect();
    }, delay);
  }

  private startHeartbeat(): void {
    this.stopHeartbeat();
    this.heartbeatTimer = setInterval(() => {
      const ws = this.socket;
      if (!ws || ws.readyState !== WebSocket.OPEN) return;
      if (Date.now() - this.lastPongAt > HEARTBEAT_TIMEOUT_MS) {
        // 长时间未收到 pong：视为半开连接，主动断开触发退避重连
        try {
          ws.close();
        } catch {
          /* 忽略关闭异常 */
        }
        return;
      }
      try {
        ws.send(JSON.stringify({ type: 'ping' }));
      } catch {
        /* 发送失败由 onclose 统一处理 */
      }
    }, HEARTBEAT_INTERVAL_MS);
  }

  private stopHeartbeat(): void {
    if (this.heartbeatTimer) {
      clearInterval(this.heartbeatTimer);
      this.heartbeatTimer = null;
    }
  }

  private clearReconnectTimer(): void {
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
  }

  private clearReadyTimer(): void {
    if (this.readyTimer) {
      clearTimeout(this.readyTimer);
      this.readyTimer = null;
    }
  }

  private closeSocket(): void {
    const ws = this.socket;
    this.socket = null;
    this.clearReadyTimer();
    if (!ws) return;
    ws.onopen = null;
    ws.onmessage = null;
    ws.onclose = null;
    ws.onerror = null;
    try {
      if (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING) {
        ws.close();
      }
    } catch {
      /* 忽略关闭异常 */
    }
  }

  private emit(event: RealtimeEvent): void {
    for (const listener of Array.from(this.eventListeners)) {
      try {
        listener(event);
      } catch {
        /* 单个监听器异常不影响其他订阅者 */
      }
    }
  }

  private setStatus(status: RealtimeStatus): void {
    if (this.status === status) return;
    this.status = status;
    for (const listener of Array.from(this.statusListeners)) {
      try {
        listener(status);
      } catch {
        /* 单个监听器异常不影响其他订阅者 */
      }
    }
  }
}

/** 全局单例：布局负责 start/stop，消息中心与公告页只订阅事件与状态 */
export const realtimeClient = new RealtimeClient();
