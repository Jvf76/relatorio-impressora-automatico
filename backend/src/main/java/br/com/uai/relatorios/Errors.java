package br.com.uai.relatorios;

import java.util.Map;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class Errors {
  @ExceptionHandler(IllegalArgumentException.class)
  ResponseEntity<?> invalid(IllegalArgumentException e) {
    String code = e.getMessage();
    if (code == null || !code.matches("[A-Z_]{3,60}")) code = "REQUEST_INVALID";
    return ResponseEntity.status(
            code.equals("DEVICE_UNAUTHORIZED") ? 401 : code.equals("RATE_LIMIT") ? 429 : 400)
        .body(Map.of("code", code));
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<?> other(Exception e) {
    return ResponseEntity.status(400).body(Map.of("code", "REQUEST_FAILED"));
  }
}
