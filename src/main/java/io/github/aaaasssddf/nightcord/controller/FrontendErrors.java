package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.exception.CommentException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;

@Order(0)
@RestControllerAdvice(assignableTypes = {WalineController.class, TwikooController.class})
public class FrontendErrors {
    @ExceptionHandler({CommentException.class, IllegalArgumentException.class, ConstraintViolationException.class,
            ServletRequestBindingException.class, MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class})
    public ResponseEntity<?> invalidRequest(Exception exception, HttpServletRequest request) {
        String message = exception instanceof CommentException || exception instanceof IllegalArgumentException
                ? exception.getMessage() : "Invalid comment request";
        if (request.getRequestURI().substring(request.getContextPath().length()).startsWith("/api/twikoo")) {
            return ResponseEntity.ok(Map.of("code", "INVALID_REQUEST", "message", message));
        }
        return ResponseEntity.badRequest().body(new WalineController.Response(400, message, null));
    }
}
