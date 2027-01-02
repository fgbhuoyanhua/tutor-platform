package com.tutor.platform.realtime;

import java.util.Map;

/**
 * 实时事件跨实例广播通道抽象：本实例已直接投递给本地会话，再通过该通道通知其他实例。
 */
public interface RealtimeClusterPublisher {

    /** 向指定用户的所有在线实例广播轻量事件 */
    void publishToUser(Long uid, Map<String, Object> event);

    /** 向全部在线实例广播公共事件（公告等） */
    void publishBroadcast(Map<String, Object> event);
}
