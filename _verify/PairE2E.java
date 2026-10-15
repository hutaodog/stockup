// 跨端联调：直接用模组 jar 里的核心类去兑换网页发的配对码（不是模拟，是真调用它的 BridgeClient）
// 用法: java -cp "<mod.jar>;<本目录>" PairE2E <baseUrl> <token> <code> <playerUuid> <playerName>
import com.example.stockup.core.BridgeClient;
import com.example.stockup.core.Contract;
import com.example.stockup.core.StockupCommand;

public class PairE2E {
    public static void main(String[] args) throws Exception {
        if (args.length < 5) {
            System.err.println("需要参数: baseUrl token code playerUuid playerName");
            System.exit(2);
        }
        String baseUrl = args[0], token = args[1], code = args[2], uuid = args[3], name = args[4];

        BridgeClient client = new BridgeClient(baseUrl, token);
        System.out.println("模组侧配置: baseUrl=" + client.baseUrl() + " token=" + (token.isEmpty() ? "(空)" : "已配置"));

        // 1) 正常兑换
        BridgeClient.RawResponse r = client.pairRaw(new Contract.PairReq(code, uuid, name));
        System.out.println("PAIR_STATUS=" + r.status());
        System.out.println("PAIR_BODY=" + r.body());
        Contract.PairResp parsed = Contract.PairResp.fromJson(com.example.stockup.core.Json.parseObject(r.body()));
        System.out.println("PAIR_OK=" + parsed.ok() + " bound=" + parsed.bound() + " playerName=" + parsed.playerName() + " error=" + parsed.error());
        if (parsed.ok()) {
            System.out.println("模组会显示: " + StockupCommand.pairOk(parsed.playerName()));
        }

        // 2) 用一个不存在的码（验证错误路径的真实表现）
        BridgeClient.RawResponse bad = client.pairRaw(new Contract.PairReq("ZZZ-000", uuid, name));
        System.out.println("BAD_STATUS=" + bad.status());
        System.out.println("BAD_BODY=" + bad.body());
        System.out.println("模组会显示: " + StockupCommand.MSG_PAIR_INVALID);
    }
}
