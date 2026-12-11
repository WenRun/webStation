package wenrun.webStation.http;

import org.springframework.http.HttpStatus;

public class RequestFailure extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public RequestFailure(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
}
