package wenrun.webStation.bootstrap;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;

public final class DatabaseMigration {
    private DatabaseMigration() {
    }

    public static MigrateResult migrate(DataSource dataSource) {
        // 仅显式命令或集成测试执行；不接管已有未登记的库，也不允许清空库。
        return Flyway.configure()
                .dataSource(dataSource)
                .validateMigrationNaming(true)
                .baselineOnMigrate(false)
                .cleanDisabled(true)
                .load()
                .migrate();
    }
}
