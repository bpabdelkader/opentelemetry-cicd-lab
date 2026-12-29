package ngenia.com.api;

import ngenia.com.service.CommerceExceptions;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import static ngenia.com.api.ApiModels.ApiError;

/** @author bpabdelkader */
@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler({CommerceExceptions.ProductNotFoundException.class,
            CommerceExceptions.OrderNotFoundException.class})
    public ResponseEntity<ApiError> notFound(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiError.of("not_found", exception.getMessage()));
    }

    @ExceptionHandler({CommerceExceptions.InsufficientStockException.class,
            CommerceExceptions.InvalidOrderStateException.class})
    public ResponseEntity<ApiError> conflict(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiError.of("conflict", exception.getMessage()));
    }

    @ExceptionHandler(CommerceExceptions.PaymentGatewayException.class)
    public ResponseEntity<ApiError> paymentFailure(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(ApiError.of("payment_gateway_error", exception.getMessage()));
    }

    @ExceptionHandler({IllegalArgumentException.class, MethodArgumentNotValidException.class})
    public ResponseEntity<ApiError> badRequest(Exception exception) {
        String message = exception instanceof MethodArgumentNotValidException validation
                ? validation.getBindingResult().getFieldErrors().stream()
                    .map(error -> error.getField() + ": " + error.getDefaultMessage())
                    .findFirst().orElse("Invalid request")
                : exception.getMessage();
        return ResponseEntity.badRequest().body(ApiError.of("bad_request", message));
    }
}
