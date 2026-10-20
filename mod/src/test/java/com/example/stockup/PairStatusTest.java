package com.example.stockup;

import com.example.stockup.core.BridgeClient;
import com.example.stockup.core.BridgeOutbox;
import com.example.stockup.core.Contract;
import com.example.stockup.core.ModSession;
import com.example.stockup.core.StockupCommand;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.2.0 ①：配对状态**只能**来自最近一次 handshake 响应的 {@code bound}，
 * 本地缓存的 {@code playerName} 绝不能让它变成「已配对」。
 */
class PairStatusTest {

    private static final String UUID = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";
    /** 用户配置里残留的旧名字（服务端重置过库，早就不认了）。 */
    private static final String STALE_NAME = "Ayanami005";

    private StubBridgeServer stub;
    private BridgeClient client;
    private final AtomicLong clock = new AtomicLong(1_700_000_000_000L);

    @BeforeEach
    void setUp() throws IOException {
        stub = new StubBridgeServer();
        client = new BridgeClient(stub.baseUrl(), "tok");
    }

    @AfterEach
    void tearDown() {
        stub.close();
    }

    private ModSession session(BridgeClient bridge) {
        BridgeOutbox outbox = new BridgeOutbox(bridge, BridgeOutbox.defaultPolicy(), millis -> {
        }, new BridgeOutbox.Listener() {
        });
        return new ModSession(bridge, outbox, Runnable::run, clock::get, UUID, STALE_NAME, "26.2", "1.2.0", 700L);
    }

    @Test
    @DisplayName("① handshake bound=true → 已配对（名字取服务端返回的）")
    void boundTrueMeansPaired() {
        stub.setHandshakeBound(true);
        stub.setHandshakePlayerName("zxdnb");
        ModSession session = session(client);

        session.tick(clock.get());

        assertEquals(ModSession.PairStatus.BOUND, session.pairStatus());
        assertTrue(session.bound());
        assertEquals("已配对：zxdnb", session.pairStatusText());
        assertNotNull(session.lastHandshake());
        assertTrue(session.lastHandshake().bound());
    }

    @Test
    @DisplayName("① handshake bound=false → 未配对 + 可操作提示（不显示已配对）")
    void boundFalseMeansUnpaired() {
        stub.setHandshakeBound(false);
        ModSession session = session(client);

        session.tick(clock.get());

        assertEquals(ModSession.PairStatus.UNBOUND, session.pairStatus());
        assertFalse(session.bound());
        String text = session.pairStatusText();
        assertTrue(text.startsWith("未配对"), text);
        assertTrue(text.contains("/stockup bind"), "要给可操作提示：" + text);
        assertFalse(text.contains("已配对"), text);
    }

    @Test
    @DisplayName("① 握手连不上 → 未配对·未连接（绝不乐观显示已配对）")
    void handshakeOfflineIsNeverPaired() throws IOException {
        StubBridgeServer dead = new StubBridgeServer();
        String url = dead.baseUrl();
        dead.close();
        ModSession session = session(new BridgeClient(url, "tok"));

        session.tick(clock.get());

        assertEquals(ModSession.PairStatus.OFFLINE, session.pairStatus());
        assertFalse(session.bound());
        String text = session.pairStatusText();
        assertTrue(text.contains("未配对"), text);
        assertTrue(text.contains("未连接"), text);
        assertNull(session.lastHandshake(), "没握手成功就没有握手结果");
    }

    @Test
    @DisplayName("① 配置里有 playerName 但没握手 → 仍未配对（旧名字不算配对依据）")
    void stalePlayerNameNeverMeansPaired() {
        // 还没 tick / 还没握手：哪怕构造时带着 "Ayanami005" 也不许显示已配对
        ModSession session = session(client);

        assertEquals(ModSession.PairStatus.UNKNOWN, session.pairStatus());
        assertFalse(session.bound());
        String text = session.pairStatusText();
        assertTrue(text.startsWith("未配对"), text);
        assertFalse(text.contains("已配对"), text);
        assertNull(session.lastHandshake());

        // 握手一次但服务端说没绑定 → 依然未配对（这条是用户现场）
        stub.setHandshakeBound(false);
        session.tick(clock.get());
        assertFalse(session.bound());
        assertFalse(session.pairStatusText().contains("已配对"));
    }

    @Test
    @DisplayName("① 配对码 404/code_not_found → 未配对（不是已配对）")
    void pairCodeNotFoundLeavesUnpaired() {
        stub.setPairResponse(404, "{\"ok\":false,\"error\":\"code_not_found\"}");
        ModSession session = session(client);

        ModSession.PairOutcome outcome = session.pair("EXPIRED");

        assertFalse(outcome.success());
        assertEquals(ModSession.PairStatus.UNBOUND, session.pairStatus());
        assertFalse(session.bound());
        assertEquals(StockupCommand.MSG_PAIR_INVALID, outcome.message());
    }

    @Test
    @DisplayName("① 配对码成功 → 已配对（这是另一条合法来源）")
    void pairSuccessMarksPaired() {
        stub.setPairResponse(200, "{\"ok\":true,\"bound\":true,\"playerName\":\"zxdnb\"}");
        ModSession session = session(client);

        session.pair("AB-123");

        assertEquals(ModSession.PairStatus.BOUND, session.pairStatus());
        assertTrue(session.bound());
        assertTrue(session.pairStatusText().startsWith("已配对"));
    }

    @Test
    @DisplayName("① 握手响应体坏掉 → 未配对·未连接（拿不到 bound 就不猜）")
    void brokenHandshakeBodyIsNotPaired() {
        stub.setHandshakeBody("{\"ok\":true}");
        ModSession session = session(client);

        session.tick(clock.get());

        assertFalse(session.bound());
        assertEquals(ModSession.PairStatus.OFFLINE, session.pairStatus());
        assertTrue(session.pairStatusText().contains("未连接"));
    }
}
