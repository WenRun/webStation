package wenrun.webStation.admin;

import wenrun.webStation.http.RequestFailure;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;

final class LanOrigins {
    private static final int MAX_ORIGINS = 24;
    private static final int MAX_ORIGIN_LENGTH = 256;

    private LanOrigins() {}

    /** 归一化为与浏览器比较的原点字符串，只做格式校验，不将内网来源当成授权条件。 */
    static List<String> normalize(List<String> values) {
        if (values.size() > MAX_ORIGINS) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_LAN_ORIGIN", "内网入口最多配置 24 项。");
        }
        var normalized = new LinkedHashSet<String>();
        for (int i = 0; i < values.size(); i++) {
            try {
                normalized.add(normalizeOrigin(values.get(i)));
            } catch (IllegalArgumentException | URISyntaxException | UnknownHostException invalid) {
                throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_LAN_ORIGIN",
                        "第 " + (i + 1) + " 项内网入口无效，请使用 HTTP(S) 协议、主机和可选端口，不包含路径、参数或凭据。");
            }
        }
        return List.copyOf(normalized);
    }

    private static String normalizeOrigin(String value) throws URISyntaxException, UnknownHostException {
        String input = value.strip();
        if (input.length() > MAX_ORIGIN_LENGTH) throw new IllegalArgumentException();
        URI uri = new URI(input);
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost();
        if (!(scheme.equals("http") || scheme.equals("https")) || host == null
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !("".equals(uri.getRawPath()) || "/".equals(uri.getRawPath()))) throw new IllegalArgumentException();
        int port = uri.getPort();
        if (port == 0 || port > 65535 || (port == -1 && !uri.getRawAuthority().equals(host))) {
            throw new IllegalArgumentException();
        }
        String normalizedHost = host.startsWith("[") ? normalizeIpv6(host) : normalizeName(host);
        boolean defaultPort = port == -1 || (scheme.equals("http") ? port == 80 : port == 443);
        return scheme + "://" + normalizedHost + (defaultPort ? "" : ":" + port);
    }

    private static String normalizeName(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        String domain = lower.endsWith(".") ? lower.substring(0, lower.length() - 1) : lower;
        String suffix = domain.substring(domain.lastIndexOf('.') + 1);
        // 避免浏览器把简写、十六进制或八进制 IPv4 解释成另一地址。
        if (suffix.matches("[0-9]+|0x[0-9a-f]*")) {
            String[] octets = domain.split("\\.", -1);
            if (octets.length != 4) throw new IllegalArgumentException();
            for (String item : octets) {
                if (!item.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(item) > 255) throw new IllegalArgumentException();
            }
            return domain;
        }
        return lower;
    }

    private static String normalizeIpv6(String host) throws UnknownHostException {
        if (host.indexOf('%') >= 0) throw new IllegalArgumentException();
        // URI 已验证方括号中是 IPv6 字面量，此处只解析数字，不查询主机或探测网络。
        byte[] bytes = InetAddress.getByName(host).getAddress();
        if (bytes.length == 4) {
            byte[] mapped = new byte[16];
            mapped[10] = mapped[11] = (byte) 0xff;
            System.arraycopy(bytes, 0, mapped, 12, 4);
            bytes = mapped;
        }
        String[] groups = new String[8];
        // 浏览器用最早出现的最长连续零段压缩；单个零不压缩。
        int bestStart = 0, bestLength = 1, runStart = 0, run = 0;
        for (int i = 0; i < groups.length; i++) {
            int group = ((bytes[2 * i] & 0xff) << 8) | (bytes[2 * i + 1] & 0xff);
            groups[i] = Integer.toHexString(group);
            if (group == 0) {
                if (run == 0) runStart = i;
                if (++run > bestLength) { bestStart = runStart; bestLength = run; }
            } else run = 0;
        }
        if (bestLength == 1) return "[" + String.join(":", groups) + "]";
        var parts = Arrays.asList(groups);
        return "[" + String.join(":", parts.subList(0, bestStart)) + "::"
                + String.join(":", parts.subList(bestStart + bestLength, 8)) + "]";
    }
}
