package wenrun.webStation.site;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientNetworkTest {
    @Test
    void classifiesPrivateLoopbackLinkLocalAndOverlayAddressesAsLan() {
        for (String lan : new String[] {"10.0.0.1", "10.255.255.254", "172.16.0.1", "172.31.255.254", "192.168.1.20",
                "127.0.0.1", "127.8.8.8", "169.254.10.1", "100.64.0.1", "100.127.255.254",
                "::1", "0:0:0:0:0:0:0:1", "fe80::1", "fc00::1", "fd12:3456::1", "::ffff:192.168.1.5"}) {
            assertThat(ClientNetwork.classify(lan)).as(lan).isEqualTo("lan");
        }
    }

    @Test
    void classifiesPublicAddressesAsWan() {
        for (String wan : new String[] {"8.8.8.8", "172.15.255.255", "172.32.0.1", "192.169.0.1", "100.63.255.255", "100.128.0.1",
                "2001:db8::1", "2606:4700::1111", "::ffff:8.8.8.8"}) {
            assertThat(ClientNetwork.classify(wan)).as(wan).isEqualTo("wan");
        }
    }

    @Test
    void treatsAnythingThatIsNotAnAddressLiteralAsUnknown() {
        // 含主机名的值不会交给域名解析：这里全部在解析前就被拒绝或按字面量解析失败。
        for (String unknown : new String[] {"", "nas.example.test", "localhost", "192.168.1", "192.168.1.256", "01.2.3.4",
                "fe80::1%eth0", "192.168.1.1:8080", "[::1]", "abc:def", "0.0.0.0", "::"}) {
            assertThat(ClientNetwork.classify(unknown)).as(unknown).isEqualTo("unknown");
        }
    }

    @Test
    void ignoresForwardedForUnlessTheDeploymentTrustsTheReverseProxy() {
        var request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-For", "203.0.113.9, 192.168.1.20");
        assertThat(new ClientNetwork(false).resolve(request)).isEqualTo("unknown");
        assertThat(new ClientNetwork(true).resolve(request)).isEqualTo("lan");
    }

    @Test
    void usesOnlyTheEntryAppendedByTheNearestProxy() {
        assertThat(ClientNetwork.fromForwardedFor("203.0.113.9")).isEqualTo("wan");
        assertThat(ClientNetwork.fromForwardedFor("192.168.1.20, 203.0.113.9")).isEqualTo("wan");
        assertThat(ClientNetwork.fromForwardedFor("unknown, 10.1.2.3")).isEqualTo("lan");
        // 客户端自己加的条目排在前面，不作为依据；最后一项不是地址时按未知处理。
        assertThat(ClientNetwork.fromForwardedFor("192.168.1.20, unknown")).isEqualTo("unknown");
        assertThat(ClientNetwork.fromForwardedFor("")).isEqualTo("unknown");
        assertThat(ClientNetwork.fromForwardedFor(null)).isEqualTo("unknown");
        assertThat(new ClientNetwork(true).resolve(new MockHttpServletRequest())).isEqualTo("unknown");
    }
}
