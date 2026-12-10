package services;

/** An error with a friendly message that is shown to the user. */
public class ApiException extends RuntimeException {
    public final int status;

    public ApiException(String message) {
        this(400, message);
    }

    public ApiException(int status, String message) {
        super(message);
        this.status = status;
    }
}
