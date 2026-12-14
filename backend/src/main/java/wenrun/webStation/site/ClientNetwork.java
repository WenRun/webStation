package wenrun.webStation.site;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;

/**
 * 判断访问者是否处在内网，结论只交给已登录用户本人在内外网地址之间做选择。
 *
 * <p>默认不读反向代理的转发头：应用没有配置可信代理，转发头可以由客户端伪造，限流等处也一律按实际连接来源计算。
 * 部署者确认应用只经会覆写 {@code X-Forwarded-For} 的反代对外提供后，才打开 {@code webstation.trust-forwarded-for}。
 * 这里的结论不进入限流、授权或审计，也不记录访客地址；即使被伪造，也只影响伪造者自己看到的提示。
 */
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ClientNetwork {
    static final String LAN = "lan";
    static final String WAN = "wan";
    static final String UNKNOWN = "unknown";

    private static final Pattern IPV4 = Pattern.compile("(?:0|[1-9][0-9]{0,2})(?:\\.(?:0|[1-9][0-9]{0,2})){3}");
    private static final Pattern IPV6_CHARACTERS = Pattern.compile("[0-9a-fA-F:.]+");

    private final boolean trustForwardedFor;

    ClientNetwork(@Value("${webstation.trust-forwarded-for:false}") boolean trustForwardedFor) {
        this.trustForwardedFor = trustForwardedFor;
    }

    /** 只取 {@code X-Forwarded-For} 的最后一项，即最近一跳代理看到的对端；开关关闭或没有可用地址时返回未知。 */
    public String resolve(HttpServletRequest request) {
        if (!trustForwardedFor) return UNKNOWN;
        return fromForwardedFor(request.getHeader("X-Forwarded-For"));
    }

    static String fromForwardedFor(String header) {
        if (header == null) return UNKNOWN;
        int comma = header.lastIndexOf(',');
        return classify((comma < 0 ? header : header.substring(comma + 1)).strip());
    }

    /**
     * 归类 IP 字面量：私有网段、回环、链路本地、IPv6 唯一本地范围和叠加网络（100.64.0.0/10）算内网，
     * 其余合法地址算外网，无法解析或未指定地址算未知。只接受字面量，不做域名解析。
     */
    static String classify(String literal) {
        if (literal.isEmpty() || literal.length() > 45) return UNKNOWN;
        boolean ipv4 = IPV4.matcher(literal).matches();
        boolean ipv6 = !ipv4 && literal.indexOf(':') >= 0 && IPV6_CHARACTERS.matcher(literal).matches();
        if (!ipv4 && !ipv6) return UNKNOWN;
        final InetAddress address;
        try {
            // 两种字面量都以十六进制字符或冒号开头，JDK 只按地址解析，不会去查 DNS；格式不对直接抛异常。
            address = InetAddress.getByName(literal);
        } catch (UnknownHostException invalid) {
            return UNKNOWN;
        }
        if (address.isAnyLocalAddress()) return UNKNOWN;
        if (address.isSiteLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()) return LAN;
        byte[] raw = address.getAddress();
        if (raw.length == 16) {
            // fc00::/7：IPv6 唯一本地地址，JDK 没有现成判断。
            return (raw[0] & 0xFE) == 0xFC ? LAN : WAN;
        }
        // 100.64.0.0/10：运营商级 NAT 地址段，也是 Tailscale 等叠加网络使用的范围。
        return (raw[0] & 0xFF) == 100 && (raw[1] & 0xC0) == 64 ? LAN : WAN;
    }
}
