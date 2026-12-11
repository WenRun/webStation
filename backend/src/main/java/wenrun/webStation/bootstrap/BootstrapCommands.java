package wenrun.webStation.bootstrap;

import wenrun.webStation.WebStationApplication;
import wenrun.webStation.account.AccountCredentials;
import java.io.Console;
import java.nio.CharBuffer;
import java.util.Arrays;
import javax.sql.DataSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

public final class BootstrapCommands {
    private BootstrapCommands() {
    }

    public static int run(String[] args) {
        if (Arrays.equals(args, new String[] { "--help" })) {
            usage();
            return 0;
        }
        if (Arrays.equals(args, new String[] { "migrate" })) {
            try (var context = open()) {
                var result = DatabaseMigration.migrate(context.getBean(DataSource.class));
                System.out.printf("Flyway 初始化/迁移完成，本次执行 %d 项。%n", result.migrationsExecuted);
                return 0;
            } catch (RuntimeException e) {
                System.err.printf("Flyway 执行失败（%s）。请检查 MySQL 连接、权限和现有 schema。%n", e.getClass().getSimpleName());
                return 1;
            }
        }
        if (args.length == 3 && args[0].equals("admin") && args[1].equals("init")) {
            return initialize(args[2]);
        }
        usage();
        return 2;
    }

    private static int initialize(String input) {
        char[] password = null;
        char[] confirmation = null;
        try {
            var username = AccountCredentials.normalizeUsername(input);
            Console console = System.console();
            if (console == null) {
                System.err.println("管理员初始化需要交互终端；不接受命令行参数、环境变量或管道传递管理员口令。");
                return 2;
            }
            password = console.readPassword("首个管理员密码（15–128 个字符）：");
            confirmation = console.readPassword("再次输入密码：");
            AccountCredentials.validatePassword(password, confirmation);
            String hash = AccountCredentials.passwordEncoder().encode(CharBuffer.wrap(password));
            try (var context = open()) {
                context.getBean(FirstAdminInitializer.class).initialize(username, hash);
            }
            System.out.printf("已初始化首个管理员 %s 及其工作区。%n", username.display());
            return 0;
        } catch (IllegalArgumentException | FirstAdminInitializer.InitializationRejected e) {
            System.err.println(e.getMessage());
            return 2;
        } catch (RuntimeException e) {
            System.err.printf("管理员初始化失败（%s）。请检查 MySQL 配置并先执行 migrate。%n", e.getClass().getSimpleName());
            return 1;
        } finally {
            // 使用后清理 CLI 持有的口令字符数组。
            if (password != null) Arrays.fill(password, '\0');
            if (confirmation != null) Arrays.fill(confirmation, '\0');
        }
    }

    private static ConfigurableApplicationContext open() {
        // 命令模式沿用环境配置，但不启动 HTTP 监听。
        return new SpringApplicationBuilder(WebStationApplication.class).web(WebApplicationType.NONE).run();
    }

    private static void usage() {
        System.out.println("用法：java -jar webstation.jar [migrate | admin init <username> | --help]");
    }
}
