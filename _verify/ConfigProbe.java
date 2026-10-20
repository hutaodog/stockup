// 用模组自己的 StockupConfig 读配置文件，并用它造出的 BridgeClient 真打一次服务端 health
// 用法: java -cp "<mod.jar>;<本目录>" ConfigProbe <config.json> <legacyTokenFile>
import com.example.stockup.core.StockupConfig;

public class ConfigProbe {
    public static void main(String[] args) throws Exception {
        java.nio.file.Path cfg = java.nio.file.Path.of(args[0]);
        java.nio.file.Path legacy = args.length > 1 ? java.nio.file.Path.of(args[1]) : null;
        StockupConfig.Resolved r = StockupConfig.load(cfg, System.getenv(), legacy);
        System.out.println("resolved      = " + r);
        System.out.println("tokenConfigured = " + r.tokenConfigured());
        var client = r.newClient();
        System.out.println("client.baseUrl = " + client.baseUrl());
        System.out.println("health        = " + client.health());
        System.out.println("save()        = " + r.saved().save());
    }
}
