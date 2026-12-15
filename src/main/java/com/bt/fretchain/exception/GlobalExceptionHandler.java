package com.bt.fretchain.exception;

import com.bt.fretchain.bean.ResponseData;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.io.IOException;

@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler {


    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ResponseData> handleBadRequest(BadRequestException e) {
        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(400)
                        .message(e.getMessage())
                        .build()
        );
    }

    /**
     * A form value that breaks a rule (for example a delivery radius above the allowed 100 km) is a mistake of the person filling the
     * form, not a server fault: say which field and what is wrong, instead of "something went wrong" and a stack trace in the log.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ResponseData> handleInvalid(MethodArgumentNotValidException e) {
        String text = e.getBindingResult().getFieldErrors().stream()
                .map(f -> humanize(f.getField()) + " " + f.getDefaultMessage())
                .distinct()
                .limit(3)
                .reduce((a, b) -> a + "; " + b)
                .orElse("Some values are not valid");
        log.warn("Invalid request: {}", text);
        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(400)
                        .message(text)
                        .build()
        );
    }

    /** deliveryRadiusKm -> "Delivery radius km" */
    private static String humanize(String field) {
        String last = field.contains(".") ? field.substring(field.lastIndexOf('.') + 1) : field;
        String spaced = last.replaceAll("([a-z0-9])([A-Z])", "$1 $2").toLowerCase();
        return spaced.isEmpty() ? field : Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ResponseData> handleNotFound(ResourceNotFoundException e) {
        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(404)
                        .message(e.getMessage())
                        .build()
        );
    }

    @ExceptionHandler(DuplicateResourceException.class)
    public ResponseEntity<ResponseData> handleDuplicate(DuplicateResourceException e) {
        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(409)
                        .message(e.getMessage())
                        .build()
        );
    }

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ResponseData> handleUnauthorized(UnauthorizedException e) {
        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(401)
                        .message(e.getMessage())
                        .build()
        );
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ResponseData> handleForbidden(ForbiddenException e) {
        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(403)
                        .message(e.getMessage())
                        .build()
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ResponseData> handleGeneric(Exception e) {
        log.error("Unexpected error", e);

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(500)
                        .message("something.went.wrong")
                        .build()
        );
    }
}