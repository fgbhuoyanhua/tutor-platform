package com.tutor.platform.realtime;

import com.tutor.platform.common.BizException;
import com.tutor.platform.config.RealtimeProperties;
import com.tutor.platform.security.UserStatusCache;
import com.tutor.platform.vo.RealtimeTicketVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RealtimeTicketServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOps;
    @Mock
    private UserStatusCache userStatusCache;

    private RealtimeProperties properties;
    private RealtimeTicketService service;

    @BeforeEach
    void setUp() {
        properties = new RealtimeProperties();
        properties.setAllowedOrigins(List.of("http://localhost:5173"));
        service = new RealtimeTicketService(redisTemplate, properties, userStatusCache);
    }

    @Test
    @DisplayName("issue：生成高熵不透明票据，Redis 绑定 uid:tokenVersion 并设置 60 秒 TTL")
    void issueStoresRandomTicketWithTtlAndBinding() {
        when(userStatusCache.getSnapshot(4L)).thenReturn(new UserStatusCache.AuthSnapshot(1, 0));
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        RealtimeTicketVO vo = service.issue(4L);

        assertNotNull(vo.getTicket());
        assertTrue(vo.getTicket().length() >= 43, "32 字节 Base64URL 至少 43 字符");
        assertTrue(vo.getTicket().matches("[A-Za-z0-9_-]+"), "票据应为 URL 安全随机串");
        assertEquals(60L, vo.getExpiresIn());
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> valueCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOps).set(keyCaptor.capture(), valueCaptor.capture(), eq(60L), eq(TimeUnit.SECONDS));
        assertTrue(keyCaptor.getValue().startsWith(RealtimeTicketService.KEY_PREFIX));
        assertEquals(RealtimeTicketService.KEY_PREFIX + vo.getTicket(), keyCaptor.getValue());
        assertEquals("4:0", valueCaptor.getValue());
    }

    @Test
    @DisplayName("issue：同一用户多次取票互不相同，不同用户票据与绑定值隔离")
    void issueGeneratesUniqueTicketsAndIsolatesUsers() {
        when(userStatusCache.getSnapshot(4L)).thenReturn(new UserStatusCache.AuthSnapshot(1, 2));
        when(userStatusCache.getSnapshot(5L)).thenReturn(new UserStatusCache.AuthSnapshot(1, 0));
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        RealtimeTicketVO a1 = service.issue(4L);
        RealtimeTicketVO a2 = service.issue(4L);
        RealtimeTicketVO b = service.issue(5L);

        assertNotEquals(a1.getTicket(), a2.getTicket());
        assertNotEquals(a1.getTicket(), b.getTicket());
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> valueCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOps, times(3)).set(keyCaptor.capture(), valueCaptor.capture(), eq(60L), eq(TimeUnit.SECONDS));
        assertEquals(List.of("4:2", "4:2", "5:0"), valueCaptor.getAllValues());
        assertEquals(3, keyCaptor.getAllValues().stream().distinct().count());
    }

    @Test
    @DisplayName("issue：TTL 配置非法时至少 1 秒，响应 expiresIn 与配置一致")
    void issueUsesMinimumOneSecondTtl() {
        properties.setTicketTtlSeconds(0);
        when(userStatusCache.getSnapshot(4L)).thenReturn(new UserStatusCache.AuthSnapshot(1, 1));
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        RealtimeTicketVO vo = service.issue(4L);

        assertEquals(1L, vo.getExpiresIn());
        verify(valueOps).set(anyString(), eq("4:1"), eq(1L), eq(TimeUnit.SECONDS));
    }

    @Test
    @DisplayName("issue：通道关闭返回 503，不访问 Redis 与账号状态")
    void issueDisabledReturns503() {
        properties.setEnabled(false);
        BizException e = assertThrows(BizException.class, () -> service.issue(4L));
        assertEquals(503, e.getCode());
        verifyNoInteractions(redisTemplate, userStatusCache);
    }

    @Test
    @DisplayName("issue：未登录/账号不存在返回 401，账号禁用返回 403")
    void issueRejectsUnauthenticatedOrDisabledAccount() {
        BizException nullUid = assertThrows(BizException.class, () -> service.issue(null));
        assertEquals(401, nullUid.getCode());

        when(userStatusCache.getSnapshot(4L)).thenReturn(null);
        BizException missing = assertThrows(BizException.class, () -> service.issue(4L));
        assertEquals(401, missing.getCode());

        when(userStatusCache.getSnapshot(4L)).thenReturn(new UserStatusCache.AuthSnapshot(0, 0));
        BizException disabled = assertThrows(BizException.class, () -> service.issue(4L));
        assertEquals(403, disabled.getCode());
        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("issue：Redis 不可用时 fail closed 返回 503，不降级放行")
    void issueFailsClosedWhenRedisUnavailable() {
        when(userStatusCache.getSnapshot(4L)).thenReturn(new UserStatusCache.AuthSnapshot(1, 0));
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        doThrow(new RuntimeException("redis down"))
                .when(valueOps).set(anyString(), anyString(), anyLong(), eq(TimeUnit.SECONDS));

        BizException e = assertThrows(BizException.class, () -> service.issue(4L));
        assertEquals(503, e.getCode());
        assertEquals("实时消息通道暂不可用，请稍后重试", e.getMessage());
    }

    @SuppressWarnings("unchecked")
    private void stubConsume(String key, String... results) {
        when(redisTemplate.execute(any(RedisScript.class), eq(Collections.singletonList(key)), any(Object[].class)))
                .thenReturn(results[0], java.util.Arrays.copyOfRange(results, 1, results.length));
    }

    @Test
    @DisplayName("consume：有效票据原子消费一次并返回绑定载荷，重放返回 null")
    void consumeValidTicketOnceAndRejectReplay() {
        String key = RealtimeTicketService.KEY_PREFIX + "ticket-a";
        stubConsume(key, "4:2", null);

        RealtimeTicketService.TicketPayload payload = service.consume("ticket-a");
        assertNotNull(payload);
        assertEquals(4L, payload.uid());
        assertEquals(2, payload.tokenVersion());

        assertNull(service.consume("ticket-a"), "同一票据第二次消费必须失败");
        verify(redisTemplate, times(2)).execute(any(RedisScript.class), eq(Collections.singletonList(key)), any(Object[].class));
    }

    @Test
    @DisplayName("consume：未知/过期票据返回 null")
    void consumeUnknownReturnsNull() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class))).thenReturn(null);
        assertNull(service.consume("missing"));
        verify(redisTemplate).execute(any(RedisScript.class),
                eq(Collections.singletonList(RealtimeTicketService.KEY_PREFIX + "missing")), any(Object[].class));
    }

    @Test
    @DisplayName("consume：空值/超长票据直接拒绝，不访问 Redis")
    void consumeRejectsBlankOrOversizedTicket() {
        assertNull(service.consume(null));
        assertNull(service.consume(""));
        assertNull(service.consume("   "));
        assertNull(service.consume("x".repeat(129)));
        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("consume：通道关闭时拒绝，不访问 Redis")
    void consumeDisabledReturnsNull() {
        properties.setEnabled(false);
        assertNull(service.consume("ticket-a"));
        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("consume：Redis 异常时 fail closed 返回 null")
    void consumeFailsClosedWhenRedisUnavailable() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenThrow(new RuntimeException("redis down"));
        assertNull(service.consume("ticket-a"));
    }

    @Test
    @DisplayName("consume：Redis 中损坏的绑定值按无效票据拒绝")
    void consumeMalformedStoredValueReturnsNull() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn("no-colon", ":4", "abc:1", "4:abc");
        assertNull(service.consume("t1"));
        assertNull(service.consume("t2"));
        assertNull(service.consume("t3"));
        assertNull(service.consume("t4"));
        verify(redisTemplate, times(4)).execute(any(RedisScript.class), anyList(), any(Object[].class));
        verify(valueOps, never()).set(anyString(), anyString(), anyLong(), eq(TimeUnit.SECONDS));
    }
}
