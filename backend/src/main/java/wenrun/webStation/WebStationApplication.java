package wenrun.webStation;

import wenrun.webStation.bootstrap.BootstrapCommands;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

// 网页仅使用数据库账号，不启用 Spring Boot 生成的开发账号。
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@MapperScan(basePackageClasses = WebStationApplication.class, annotationClass = Mapper.class)
public class WebStationApplication {
    public static void main(String[] args) {
        // 无参数启动 Web 服务；迁移、管理员初始化只能从部署端调用本地命令。
        if (args.length == 0) {
            SpringApplication.run(WebStationApplication.class);
        } else {
            System.exit(BootstrapCommands.run(args));
        }
    }
}
