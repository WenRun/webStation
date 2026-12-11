package wenrun.webStation.http;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

class ApiExceptionHandlerTest {
    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void doesNotRevealInternalExceptionOrTrustClientRequestId() {
        var request = new MockHttpServletRequest();
        request.addHeader(RequestMetadataFilter.REQUEST_ID_HEADER, "client-value");
        var response = handler.handleUnexpected(new IllegalStateException("private-database-message"), request);
        var data = response.getBody();
        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(data.code()).isEqualTo("INTERNAL_ERROR");
        assertThat(data.message()).doesNotContain("private-database-message");
        assertThat(data.data()).isNull();
        assertThat(data.requestId()).isNotEqualTo("client-value");
        assertThat(response.getHeaders().getFirst(RequestMetadataFilter.REQUEST_ID_HEADER)).isEqualTo(data.requestId());
    }

    @Test
    void validationUsesSafeFieldInfoInsteadOfRejectedValueOrRawMessage() throws NoSuchMethodException {
        var request = new MockHttpServletRequest();
        var binding = new BeanPropertyBindingResult(new Object(), "fixture");
        binding.addError(new FieldError("fixture", "password", "private-field-value", false, null, null, "internal-validation-message"));
        var parameter = new MethodParameter(getClass().getDeclaredMethod("fixture", String.class), 0);
        var response = handler.handleValidation(new MethodArgumentNotValidException(parameter, binding), request);
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().fieldErrors()).containsExactly(new ApiResponse.FieldError("password", "字段值不正确。"));
        assertThat(response.getBody().data()).isNull();
    }

    @Test
    void servletFallbackKeepsRealStatusButDoesNotRevealContainerErrorDetails() {
        var request = new MockHttpServletRequest();
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 503);
        request.setAttribute(RequestDispatcher.ERROR_MESSAGE, "internal-container-message");
        var response = new ServletErrorController().error(request);
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody().code()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(response.getBody().message()).doesNotContain("internal-container-message");
    }

    private void fixture(String input) {}
}
