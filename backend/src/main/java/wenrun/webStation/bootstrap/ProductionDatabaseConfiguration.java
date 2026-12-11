package wenrun.webStation.bootstrap;

import java.util.List;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

@Configuration(proxyBeanMethods = false)
@Profile("prod")
class ProductionDatabaseConfiguration {
    @Bean
    static BeanFactoryPostProcessor requireProductionDatabaseSettings(Environment environment) {
        // 在建连接池前检查配置。migrate、admin init 和 Web 服务使用同一套规则。
        return factory -> {
            for (String key : List.of("spring.datasource.url", "spring.datasource.username", "spring.datasource.password")) {
                requireSetting(environment, key);
            }
        };
    }

    private static void requireSetting(Environment environment, String key) {
        try {
            if (StringUtils.hasText(environment.getProperty(key))) {
                return;
            }
        } catch (IllegalArgumentException ignored) {
            // 环境变量未注入时，解析占位符会抛错；诊断只显示配置键，不显示配置值。
        }
        throw new IllegalStateException("prod 环境必须配置 " + key + "。");
    }
}
