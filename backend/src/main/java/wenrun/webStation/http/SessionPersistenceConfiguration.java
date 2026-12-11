package wenrun.webStation.http;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.config.SessionRepositoryCustomizer;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class SessionPersistenceConfiguration {
    // 无数据库级联：删除会话时，在同一条 SQL 中清理其关联属性。
    private static final String DELETE_WITH_ATTRIBUTES = """
            DELETE s, a
            FROM %TABLE_NAME% s
            LEFT JOIN %TABLE_NAME%_ATTRIBUTES a ON a.SESSION_PRIMARY_ID = s.PRIMARY_ID
            """;

    @Bean
    SessionRepositoryCustomizer<JdbcIndexedSessionRepository> sessionQueriesWithoutForeignKeys() {
        return repository -> {
            repository.setDeleteSessionQuery(DELETE_WITH_ATTRIBUTES + "WHERE s.SESSION_ID = ? AND s.MAX_INACTIVE_INTERVAL >= 0");
            repository.setDeleteSessionsByExpiryTimeQuery(DELETE_WITH_ATTRIBUTES + "WHERE s.EXPIRY_TIME < ?");
            // 参数顺序沿用框架。用锁定读确认会话仍存在，防止并行请求在删除会话后写入孤立属性。
            repository.setCreateSessionAttributeQuery("""
                    INSERT INTO %TABLE_NAME%_ATTRIBUTES (SESSION_PRIMARY_ID, ATTRIBUTE_NAME, ATTRIBUTE_BYTES)
                    SELECT s.PRIMARY_ID, pending.ATTRIBUTE_NAME, pending.ATTRIBUTE_BYTES
                    FROM (SELECT ? AS SESSION_PRIMARY_ID, ? AS ATTRIBUTE_NAME, ? AS ATTRIBUTE_BYTES) pending
                    JOIN %TABLE_NAME% s ON s.PRIMARY_ID = pending.SESSION_PRIMARY_ID
                    FOR SHARE OF s
                    """);
        };
    }
}
