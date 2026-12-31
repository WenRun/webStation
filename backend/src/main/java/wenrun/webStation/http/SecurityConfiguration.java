package wenrun.webStation.http;

import jakarta.servlet.DispatcherType;
import wenrun.webStation.account.AccountSessionMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfiguration {
    // 只向访客开放列出的只读入口，新加接口不默认对外暴露。页面地址的兜底规则见 SpaController#isPageAddress。
    private static final String[] PUBLIC_READ_ROUTES = {
            "/", "/help", "/privacy", "/login", "/register", "/workspace", "/workspace/account", "/workspace/cards", "/workspace/layout", "/workspace/appearance", "/workspace/backup", "/workspace/admin", "/workspace/admin/plugins", "/workspace/admin/guest", "/favicon.svg", "/assets/**",
            "/api/home", "/api/public/weather", "/api/site/public", "/api/ping", "/api/auth/csrf", "/api/public/assets/**", "/livez", "/readyz"
    };
    private static final String CSP = "default-src 'self'; script-src 'self'; style-src 'self'; "
            + "img-src 'self' data:; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'";

    @Bean
    SecurityFilterChain webstationSecurity(HttpSecurity http, JsonMapper json, AccountSessionMapper identities) throws Exception {
        var csrfTokens = new HttpSessionCsrfTokenRepository();
        csrfTokens.setHeaderName(SessionAccessFilter.CSRF_HEADER);
        return http
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                // JDBC 仅保存账号标识和代数，授权身份在请求中重新解析。
                .securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokens))
                .addFilterBefore(new SessionAccessFilter(identities, csrfTokens, json), CsrfFilter.class)
                // 动态 API 和静态指纹文件使用不同缓存策略，由各自处理器设置头。
                .headers(headers -> headers.cacheControl(cache -> cache.disable())
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CSP)))
                .authorizeHttpRequests(rules -> rules
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, PUBLIC_READ_ROUTES).permitAll()
                        .requestMatchers(HttpMethod.HEAD, PUBLIC_READ_ROUTES).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/logout", "/api/auth/register").permitAll()
                        .requestMatchers("/api/admin", "/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/me", "/api/me/**", "/api/assets", "/api/assets/**").authenticated()
                        // 未登记的页面地址返回前端壳（状态码 404），由前端显示「页面不存在」；只放行 GET/HEAD 且不像文件的地址。
                        .requestMatchers((RequestMatcher) SpaController::isPageAddress).permitAll()
                        .anyRequest().denyAll())
                .exceptionHandling(handlers -> handlers
                        .authenticationEntryPoint((request, response, error) -> {
                            if (isPrivateApi(SessionAccessFilter.path(request))) {
                                ApiErrors.write(json, request, response, HttpStatus.UNAUTHORIZED);
                            } else {
                                ApiErrors.write(json, request, response, HttpStatus.NOT_FOUND);
                            }
                        })
                        .accessDeniedHandler((request, response, error) ->
                                ApiErrors.write(json, request, response, HttpStatus.FORBIDDEN)))
                .build();
    }

    @Bean
    WebSecurityCustomizer rejectedRequests(JsonMapper json) {
        // 防火墙拒绝的请求还未到达 MVC，直接使用同一错误契约。
        return security -> security.requestRejectedHandler((request, response, error) ->
                ApiErrors.write(json, request, response, HttpStatus.BAD_REQUEST));
    }

    @Bean
    CookieSerializer sessionCookieSerializer(Environment environment) {
        DefaultCookieSerializer serializer = new DefaultCookieSerializer();
        serializer.setUseHttpOnlyCookie(true);
        // 仅回环地址上的 dev 允许本地 HTTP 登录，prod 不接受该例外。
        boolean loopbackDev = environment.acceptsProfiles(Profiles.of("dev & !prod"))
                && "127.0.0.1".equals(environment.getProperty("server.address"));
        serializer.setUseSecureCookie(!loopbackDev);
        serializer.setSameSite("Lax");
        serializer.setCookiePath("/");
        return serializer;
    }

    private static boolean isPrivateApi(String path) {
        return path.equals("/api/me") || path.startsWith("/api/me/")
                || path.equals("/api/admin") || path.startsWith("/api/admin/")
                || path.equals("/api/assets") || path.startsWith("/api/assets/");
    }

}
