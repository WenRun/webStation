package wenrun.webStation.http;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

@RestControllerAdvice
class ApiResponseAdvice implements ResponseBodyAdvice<Object> {
    /** 仅使用 Jackson JSON 转换器的响应参与包装，避免改变页面、纯文本或流。 */
    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return JacksonJsonHttpMessageConverter.class.isAssignableFrom(converterType);
    }

    /** 包装业务 API 的成功数据；保留已包装响应与 HTTP 无正文语义。 */
    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body instanceof ApiResponse<?> || !(request instanceof ServletServerHttpRequest servletRequest)
                || !(response instanceof ServletServerHttpResponse servletResponse)
                || !MediaType.APPLICATION_JSON.isCompatibleWith(selectedContentType)
                || !RequestMetadataFilter.isApi(servletRequest.getServletRequest())) return body;
        int status = servletResponse.getServletResponse().getStatus();
        if (status < 200 || status >= 300 || status == 204 || status == 205) return body;

        // 包装改变了内容长度，交给转换器重新计算，不保留为原数据设置的长度。
        response.getHeaders().remove(HttpHeaders.CONTENT_LENGTH);
        return ApiResponse.success(body, RequestMetadataFilter.requestId(servletRequest.getServletRequest()));
    }
}
