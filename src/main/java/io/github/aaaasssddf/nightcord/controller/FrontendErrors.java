package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.adapter.FrontendAdapters;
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

@Order(0)
@RestControllerAdvice(annotations = FrontendProtocol.class)
public class FrontendErrors {
    private final FrontendAdapters frontends;

    public FrontendErrors(FrontendAdapters frontends) {
        this.frontends = frontends;
    }

    @ExceptionHandler({CommentException.class, IllegalArgumentException.class, ConstraintViolationException.class,
            ServletRequestBindingException.class, MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class})
    public ResponseEntity<?> invalidRequest(Exception exception, HttpServletRequest request) {
        String message = exception instanceof CommentException || exception instanceof IllegalArgumentException
                ? exception.getMessage() : "Invalid comment request";
        return frontends.forRequest(request).invalidRequest(message == null ? "Invalid comment request" : message);
    }
}
