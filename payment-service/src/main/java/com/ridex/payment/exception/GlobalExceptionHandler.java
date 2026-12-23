package com.ridex.payment.exception;

import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.MethodArgumentNotValidException;
import com.ridex.payment.dto.response.ErrorResponse;

import jakarta.servlet.http.HttpServletRequest;

@RestControllerAdvice
public class GlobalExceptionHandler {

        @ExceptionHandler(InvalidPaymentStateException.class)
        public ResponseEntity<ErrorResponse> handleInvalidPaymentState(
                        InvalidPaymentStateException ex,
                        HttpServletRequest request) {

                ErrorResponse response = new ErrorResponse(
                                Instant.now(),
                                404,
                                "INVALID_PAYMENT_STATE",
                                ex.getMessage(),
                                request.getRequestURI(),
                                request.getHeader("X-Correlation-Id"));

                return ResponseEntity
                                .status(HttpStatus.NOT_FOUND)
                                .body(response);
        }

        @ExceptionHandler(PaymentProviderException.class)
        public ResponseEntity<ErrorResponse> handlePaymentProviderFailure(
                        PaymentProviderException ex,
                        HttpServletRequest request) {

                ErrorResponse response = new ErrorResponse(
                                Instant.now(),
                                400,
                                "BAD_PAYMENT_REQUEST",
                                ex.getMessage(),
                                request.getRequestURI(),
                                request.getHeader("X-Correlation-Id"));

                return ResponseEntity
                                .status(HttpStatus.BAD_REQUEST)
                                .body(response);
        }

        @ExceptionHandler(InvalidWebhookSignatureException.class)
        public ResponseEntity<ErrorResponse> handleInvalidWebhookSignature(
                        InvalidWebhookSignatureException ex,
                        HttpServletRequest request) {

                ErrorResponse response = new ErrorResponse(
                                Instant.now(),
                                401,
                                "INVALID_WEBHOOK_SIGNATURE",
                                ex.getMessage(),
                                request.getRequestURI(),
                                request.getHeader("X-Correlation-Id"));

                return ResponseEntity
                                .status(HttpStatus.UNAUTHORIZED)
                                .body(response);
        }

        @ExceptionHandler(InvalidCredentialsException.class)
        public ResponseEntity<ErrorResponse> handleInvalidCredentials(
                        InvalidCredentialsException ex,
                        HttpServletRequest request) {

                ErrorResponse response = new ErrorResponse(
                                Instant.now(),
                                401,
                                "INVALID_CREDENTIALS",
                                ex.getMessage(),
                                request.getRequestURI(),
                                request.getHeader("X-Correlation-Id"));

                return ResponseEntity
                                .status(HttpStatus.UNAUTHORIZED)
                                .body(response);
        }

        @ExceptionHandler(EventSerializationException.class)
        public ResponseEntity<ErrorResponse> handleEventSerializationException(
                        EventSerializationException ex,
                        HttpServletRequest request) {
                ErrorResponse response = new ErrorResponse(
                                Instant.now(),
                                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                                "EVENT_SERIALIZATION_ERROR",
                                ex.getMessage(),
                                request.getRequestURI(),
                                request.getHeader("X-Correlation-Id"));
                return ResponseEntity
                                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                                .body(response);
        }

        @ExceptionHandler(IllegalOperationException.class)
        public ResponseEntity<ErrorResponse> handleIllegalOperation(
                        IllegalOperationException ex,
                        HttpServletRequest request) {

                ErrorResponse response = new ErrorResponse(
                                Instant.now(),
                                403,
                                "ILLEGAL_OPERATION",
                                ex.getMessage(),
                                request.getRequestURI(),
                                request.getHeader("X-Correlation-Id"));

                return ResponseEntity
                                .status(HttpStatus.FORBIDDEN)
                                .body(response);
        }

        @ExceptionHandler(ResourceNotFoundException.class)
        public ResponseEntity<ErrorResponse> handleResourceNotFound(
                        ResourceNotFoundException ex,
                        HttpServletRequest request) {

                ErrorResponse response = new ErrorResponse(
                                Instant.now(),
                                404,
                                "RESOURCE_NOT_FOUND",
                                ex.getMessage(),
                                request.getRequestURI(),
                                request.getHeader("X-Correlation-Id"));

                return ResponseEntity
                                .status(HttpStatus.NOT_FOUND)
                                .body(response);
        }

        @ExceptionHandler(MethodArgumentNotValidException.class)
        public ResponseEntity<ErrorResponse> handleValidationException(
                        MethodArgumentNotValidException ex,
                        HttpServletRequest request) {

                String message = ex.getBindingResult()
                                .getFieldErrors()
                                .stream()
                                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                                .findFirst()
                                .orElse("Request validation failed");

                ErrorResponse response = new ErrorResponse(
                                Instant.now(),
                                HttpStatus.BAD_REQUEST.value(),
                                "VALIDATION_ERROR",
                                message,
                                request.getRequestURI(),
                                request.getHeader("X-Correlation-Id"));

                return ResponseEntity
                                .status(HttpStatus.BAD_REQUEST)
                                .body(response);
        }

        @ExceptionHandler(HttpMessageNotReadableException.class)
        public ResponseEntity<ErrorResponse> handleUnreadableRequest(
                        HttpMessageNotReadableException ex,
                        HttpServletRequest request) {

                ErrorResponse response = new ErrorResponse(
                                Instant.now(),
                                HttpStatus.BAD_REQUEST.value(),
                                "INVALID_REQUEST_BODY",
                                "Request body is missing, malformed, or contains invalid values",
                                request.getRequestURI(),
                                request.getHeader("X-Correlation-Id"));

                return ResponseEntity
                                .status(HttpStatus.BAD_REQUEST)
                                .body(response);
        }

        @ExceptionHandler(InvalidPaymentSignatureException.class)
        public ResponseEntity<ErrorResponse> handleInvalidPaymentSignature(
                        InvalidPaymentSignatureException ex,
                        HttpServletRequest request) {

                ErrorResponse response = new ErrorResponse(
                                Instant.now(),
                                HttpStatus.UNAUTHORIZED.value(),
                                "INVALID_PAYMENT_SIGNATURE",
                                ex.getMessage(),
                                request.getRequestURI(),
                                request.getHeader("X-Correlation-Id"));

                return ResponseEntity
                                .status(HttpStatus.UNAUTHORIZED)
                                .body(response);
        }

        @ExceptionHandler(Exception.class)
        public ResponseEntity<ErrorResponse> handleGenericException(
                        Exception ex,
                        HttpServletRequest request) {

                ErrorResponse errorResponse = new ErrorResponse(
                                Instant.now(),
                                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                                "INTERNAL_SERVER_ERROR",
                                ex.getMessage(),
                                request.getRequestURI(),
                                request.getHeader("X-Correlation-Id"));

                return ResponseEntity
                                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                                .body(errorResponse);
        }
}