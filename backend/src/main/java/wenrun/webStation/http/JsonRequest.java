package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class JsonRequest {
    private static final int MAX_BYTES = 4096;

    private JsonRequest() {}

    static JsonNode read(HttpServletRequest request, JsonMapper json, String... allowed) throws IOException {
        return read(request, json, MAX_BYTES, allowed);
    }

    static JsonNode read(HttpServletRequest request, JsonMapper json, int maxBytes, String... allowed) throws IOException {
        // 即使没有 Content-Length 也限制读取，拒绝不在接口约定内的字段。
        byte[] bytes = request.getInputStream().readNBytes(maxBytes + 1);
        if (bytes.length > maxBytes) {
            throw new RequestFailure(HttpStatus.PAYLOAD_TOO_LARGE, "REQUEST_TOO_LARGE", "请求内容过大。");
        }
        JsonNode body;
        try {
            body = json.readTree(bytes);
        } catch (JacksonException malformed) {
            throw invalidRequest();
        }
        if (body == null || body.size() == 0) throw invalidRequest();
        return onlyFields(body, allowed);
    }

    // 同一白名单规则也用于布局的嵌套对象，不能从子对象夹带所有者或公开选项。
    static JsonNode onlyFields(JsonNode body, String... allowed) {
        if (!body.isObject()) throw invalidRequest();
        int recognized = 0;
        for (String key : allowed) if (body.has(key)) recognized++;
        if (recognized != body.size()) throw invalidRequest();
        return body;
    }

    static String requiredText(JsonNode body, String key) {
        JsonNode value = body.path(key);
        if (!value.isString()) throw invalidRequest();
        return value.stringValue();
    }

    static String nullableText(JsonNode body, String key) {
        JsonNode value = body.path(key);
        return value.isMissingNode() || value.isNull() ? null : requiredText(body, key);
    }

    static Boolean optionalBoolean(JsonNode body, String key) {
        if (!body.has(key)) return null;
        var value = body.path(key);
        if (!value.isBoolean()) throw invalidRequest();
        return value.asBoolean();
    }

    static int requiredInt(JsonNode body, String key) {
        var value = body.path(key);
        if (!value.isIntegralNumber() || !value.canConvertToInt()) throw invalidRequest();
        return value.intValue();
    }

    static long requiredRevision(JsonNode body) {
        var value = body.path("baseRevision");
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 0) throw invalidRequest();
        return value.longValue();
    }

    static RequestFailure invalidRequest() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "请求内容格式不正确。");
    }
}
