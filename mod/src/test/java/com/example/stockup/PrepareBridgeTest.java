package com.example.stockup;

import com.example.stockup.core.BridgeClient;
import com.example.stockup.core.Contract;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 大图界面的「上报已备 +N」：请求体字段与 URL 逐字对第 4 节。 */
class PrepareBridgeTest {

    private static final String UUID = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";

    private StubBridgeServer stub;
    private BridgeClient client;

    @BeforeEach
    void setUp() throws IOException {
        stub = new StubBridgeServer();
        client = new BridgeClient(stub.baseUrl(), "tok");
    }

    @AfterEach
    void tearDown() {
        stub.close();
    }

    @Test
    @DisplayName("⑥ POST /api/v1/prepare：URL 与 {playerUuid, materialId, prepared} 逐字段")
    void prepareSendsExactContract() {
        Contract.PrepareResp resp = client.prepare(
                Contract.PrepareReq.of(UUID, "minecraft:dirt", 64L));

        StubBridgeServer.Req req = stub.lastRequest();
        assertEquals("POST", req.method());
        assertEquals("/api/v1/prepare", req.path());
        assertEquals(Contract.PATH_PREPARE, req.path());
        assertEquals("tok", req.token());

        Map<String, Object> body = req.json();
        assertEquals(Set.of("playerUuid", "materialId", "prepared"), body.keySet(),
                "多一个字段或少一个字段都算违约");
        assertEquals(UUID, body.get("playerUuid"));
        assertEquals("minecraft:dirt", body.get("materialId"));
        assertEquals(64L, body.get("prepared"));

        assertTrue(resp.ok());
        assertEquals(64L, resp.prepared());
    }

    @Test
    @DisplayName("⑥ 三种按钮走同一个端点：+1 / +1 组（64） / 自定义")
    void prepareStepVariants() {
        client.prepare(Contract.PrepareReq.of(UUID, "minecraft:sand", 1L));
        client.prepare(Contract.PrepareReq.of(UUID, "minecraft:sand", 64L));
        client.prepare(Contract.PrepareReq.of(UUID, "minecraft:sand", 1234L));

        assertEquals(3, stub.requests(Contract.PATH_PREPARE).size());
        assertEquals(1L, stub.requests(Contract.PATH_PREPARE).get(0).json().get("prepared"));
        assertEquals(64L, stub.requests(Contract.PATH_PREPARE).get(1).json().get("prepared"));
        assertEquals(1234L, stub.requests(Contract.PATH_PREPARE).get(2).json().get("prepared"));
    }

    @Test
    @DisplayName("⑥ prepared 不许负数；materialId 不许空")
    void prepareValidation() {
        assertEquals(0L, Contract.PrepareReq.of(UUID, "minecraft:dirt", -5L).prepared(), "负数夹到 0");
        assertEquals(0L, Contract.PrepareReq.of(UUID, "minecraft:dirt", 0L).prepared());

        assertThrows(IllegalArgumentException.class, () -> Contract.PrepareReq.of(UUID, "", 1L));
        assertThrows(IllegalArgumentException.class, () -> Contract.PrepareReq.of(UUID, "   ", 1L));
        assertThrows(IllegalArgumentException.class, () -> Contract.PrepareReq.of(UUID, null, 1L));

        assertEquals("minecraft:dirt", Contract.PrepareReq.of(UUID, "  minecraft:dirt  ", 1L).materialId(),
                "materialId 要 trim");
    }
}
