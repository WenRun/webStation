package wenrun.webStation.http;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import wenrun.webStation.account.AccountSessionMapper;
import wenrun.webStation.account.SessionIdentity;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

final class SessionAccessFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(SessionAccessFilter.class);
    private static final String USER_ID = "webstation.session.userId";
    private static final String EPOCH = "webstation.session.epoch";
    static final String CSRF_HEADER = "X-CSRF-TOKEN";

    private final AccountSessionMapper identities;
    private final CsrfTokenRepository csrfTokens;
    private final JsonMapper json;

    SessionAccessFilter(AccountSessionMapper identities, CsrfTokenRepository csrfTokens, JsonMapper json) {
        this.identities = identities;
        this.csrfTokens = csrfTokens;
        this.json = json;
    }

    static void startSession(HttpServletRequest request, SessionIdentity identity) {
        // 销毁旧会话（包括它的 CSRF token），而非把匿名会话提升为已登录会话。
        endSession(request);
        HttpSession session = request.getSession(true);
        session.setAttribute(USER_ID, identity.userId());
        session.setAttribute(EPOCH, identity.sessionEpoch());
    }

    static void endSession(HttpServletRequest request) {
        HttpSession current = request.getSession(false);
        if (current != null) current.invalidate();
        SecurityContextHolder.clearContext();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // 页面壳和静态资源无需加载 JDBC 会话；写请求仍需接受 CSRF 前置检查。
        return !path(request).startsWith("/api/") && !CsrfFilter.DEFAULT_CSRF_MATCHER.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean write = CsrfFilter.DEFAULT_CSRF_MATCHER.matches(request);
        if (write && request.getHeader(CSRF_HEADER) == null) {
            rejectCsrf(request, response);
            return;
        }
        try {
            String path = path(request);
            // 测速探针不加载会话：往返时间不受数据库影响，数据库不可用时仍能测得。
            if (path.startsWith("/api/") && !path.equals("/api/site/public") && !path.equals("/api/auth/login")
                    && !path.equals("/api/ping")) {
                resolveIdentity(request);
            }
            // 未领取令牌的写请求不得意外建立大量匿名数据库会话。
            // Spring Security 的 CsrfFilter 仍负责验证令牌值（含 XOR 解码）。
            if (write && csrfTokens.loadToken(request) == null) {
                rejectCsrf(request, response);
                return;
            }
        } catch (DataAccessException error) {
            log.warn("无法检查会话，请求 {}（{}）", request.getAttribute(RequestMetadataFilter.REQUEST_ID),
                    error.getClass().getSimpleName());
            ApiErrors.write(json, response, HttpStatus.SERVICE_UNAVAILABLE,
                    ApiErrors.error(request, "DATABASE_UNAVAILABLE", "站点数据库暂不可用，请稍后重试。"));
            return;
        }
        chain.doFilter(request, response);
    }

    private void resolveIdentity(HttpServletRequest request) {
        // 会话记录仅提供旧代数；每次请求按库中的状态、角色和工作区重建身份。
        // 这样停用、改密或撤销会话后，旧 Cookie 不能恢复授权。
        HttpSession session = request.getSession(false);
        if (session == null) return;
        Object userId = session.getAttribute(USER_ID);
        Object epoch = session.getAttribute(EPOCH);
        if (userId == null && epoch == null) return;
        SessionIdentity identity = userId instanceof String id && epoch instanceof Long value
                ? identities.findActiveIdentity(id, value) : null;
        if (identity == null) {
            endSession(request);
            return;
        }
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(identity, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + identity.role()))));
        SecurityContextHolder.setContext(context);
    }

    private void rejectCsrf(HttpServletRequest request, HttpServletResponse response) throws IOException {
        ApiErrors.write(json, request, response, HttpStatus.FORBIDDEN);
    }

    static String path(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }
}
