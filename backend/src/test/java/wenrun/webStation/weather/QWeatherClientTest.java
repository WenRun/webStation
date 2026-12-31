package wenrun.webStation.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import java.io.ByteArrayInputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpHeaders;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

class QWeatherClientTest {
    @Test
    void reverseLookupUsesLongitudeFirstAndReturnsCityWithoutDeviceCoordinates() throws Exception {
        var http = mock(HttpClient.class);
        doAnswer(call -> {
            @SuppressWarnings("unchecked") var response = (HttpResponse<java.io.InputStream>) mock(HttpResponse.class);
            when(response.statusCode()).thenReturn(200);
            when(response.headers()).thenReturn(HttpHeaders.of(Map.of(), (a, b) -> true));
            when(response.body()).thenReturn(new ByteArrayInputStream(
                    "{\"location\":[{\"name\":\"上海\",\"adm1\":\"上海\",\"country\":\"中国\",\"lat\":\"31.2\",\"lon\":\"121.5\"}]}"
                            .getBytes(StandardCharsets.UTF_8)));
            return response;
        }).when(http).send(any(HttpRequest.class), any());
        var client = new QWeatherClient(JsonMapper.builder().build(), http);
        var config = new QWeatherSettings.Config(true, "abc.qweatherapi.com", "test-key", 10);
        var cities = client.locate(config, 31.2345, 121.4567);
        assertThat(cities).hasSize(1);
        assertThat(cities.getFirst().city()).isEqualTo("上海 · 中国");
        assertThat(cities.getFirst().latitude()).isNull();
        var request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(request.capture(), any());
        assertThat(request.getValue().uri().getRawQuery()).contains("location=121.46%2C31.23");
        assertThat(client.locate(config, 91, 0)).isEmpty();
    }

    @Test
    void acceptsOnlyDedicatedHosts() {
        assertThat(QWeatherSettings.validHost("abc123.xy.qweatherapi.com")).isTrue();
        for (String host : List.of("https://abc.qweatherapi.com", "abc.qweatherapi.com.evil.test",
                "127.0.0.1", "abc.qweatherapi.com:443", "api.qweather.com", "abc.qweatherapi.com/path"))
            assertThat(QWeatherSettings.validHost(host)).isFalse();
    }

    @Test
    void cachesWeatherAndLimitsActualRequests() throws Exception {
        var json = JsonMapper.builder().build();
        var http = mock(HttpClient.class);
        doAnswer(call -> {
            @SuppressWarnings("unchecked") var response = (HttpResponse<java.io.InputStream>) mock(HttpResponse.class);
            when(response.statusCode()).thenReturn(200);
            when(response.headers()).thenReturn(HttpHeaders.of(Map.of(), (a, b) -> true));
            String body = """
                    {"temperature":{"value":20},"feelsLike":{"value":21},"humidity":0.5,
                     "wind":{"speed":{"value":2}},"condition":{"code":"100"}}
                    """;
            when(response.body()).thenReturn(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
            return response;
        }).when(http).send(any(HttpRequest.class), any());
        var client = new QWeatherClient(json, http);
        var config = new QWeatherSettings.Config(true, "abc.qweatherapi.com", "test-key", 1);
        var card = json.readTree("{\"city\":\"上海\",\"latitude\":31,\"longitude\":121}");
        assertThat(client.weatherCached(config, card, "alert")).isNotNull();
        assertThat(client.weatherCached(config, card, "alert")).isNotNull();
        var requests = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http, times(1)).send(requests.capture(), any());
        assertThat(requests.getValue().headers().firstValue("X-QW-Api-Key")).contains("test-key");
        assertThat(client.weatherCached(config, json.readTree("{\"city\":\"北京\",\"latitude\":39,\"longitude\":116}"), "alert")).isNull();
        verify(http, times(1)).send(any(HttpRequest.class), any());
    }
}
