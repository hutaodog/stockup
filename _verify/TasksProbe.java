// 用模组自己的 BridgeClient 真打任务接口，复现解析问题
// 用法: java -cp "<mod.jar>;<本目录>" TasksProbe <config.json> <legacyToken> <playerUuid>
import com.example.stockup.core.StockupConfig;

public class TasksProbe {
    public static void main(String[] args) throws Exception {
        StockupConfig.Resolved r = StockupConfig.load(
                java.nio.file.Path.of(args[0]), System.getenv(),
                args.length > 1 ? java.nio.file.Path.of(args[1]) : null);
        var client = r.newClient();
        String uuid = args[2];
        System.out.println("baseUrl = " + client.baseUrl());
        try {
            var resp = client.fetchTasks(uuid);
            System.out.println("解析成功: generatedAt=" + resp.generatedAt() + " tasks=" + resp.tasks().size());
            for (var t : resp.tasks()) System.out.println("  " + t);
        } catch (Throwable e) {
            System.out.println("解析失败（复现成功）: " + e.getClass().getName() + ": " + e.getMessage());
        }
    }
}
