package wenrun.webStation;

import wenrun.webStation.bootstrap.BootstrapCommands;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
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
