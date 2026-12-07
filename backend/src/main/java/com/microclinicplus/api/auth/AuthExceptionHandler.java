package com.microclinicplus.api.auth;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import com.microclinicplus.api.patient.PatientException;

@RestControllerAdvice
public class AuthExceptionHandler {

    @ExceptionHandler(AuthException.class)
    ProblemDetail handleAuthException(AuthException exception) {
        return problem(exception.getStatus(), title(exception.getStatus()), exception.getMessage());
    }

    @ExceptionHandler(PatientException.class)
    ProblemDetail handlePatientException(PatientException exception) {
        return problem(exception.getStatus(), title(exception.getStatus()), exception.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail handleInvalidRequest(MethodArgumentNotValidException exception) {
        Map<String, String> errors = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors().forEach(error ->
                errors.putIfAbsent(error.getField(), validationMessage(error.getCode())));
        String detail = errors.entrySet().stream()
                .map(error -> error.getKey() + ": " + error.getValue())
                .collect(Collectors.joining("; ", "Revise os campos: ", "."));
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Dados inválidos", detail);
        problem.setProperty("errors", errors);
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail handleUnreadableRequest(HttpMessageNotReadableException exception) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "Corpo da requisição inválido",
                "O JSON está malformado ou contém campos em formato incompatível. Confira nomes, tipos e valores.");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ProblemDetail handleMissingParameter(MissingServletRequestParameterException exception) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "Parâmetro obrigatório ausente",
                "Informe o parâmetro '" + exception.getParameterName() + "' na requisição.");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException exception) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "Formato de parâmetro inválido",
                "O parâmetro '" + exception.getName() + "' tem formato inválido.");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ProblemDetail handleRouteNotFound(NoResourceFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "Rota não encontrada", "A rota solicitada não existe.");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ProblemDetail handleUnsupportedMethod(HttpRequestMethodNotSupportedException exception) {
        return problem(
                HttpStatus.METHOD_NOT_ALLOWED,
                "Método não permitido",
                "Esse método HTTP não é permitido para a rota solicitada.");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ProblemDetail handleUnsupportedMediaType(HttpMediaTypeNotSupportedException exception) {
        return problem(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "Tipo de conteúdo não suportado",
                "Envie o corpo da requisição no formato JSON (Content-Type: application/json).");
    }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail handleResponseStatusException(ResponseStatusException exception) {
        String detail = exception.getReason() == null
                ? "A solicitação não pôde ser concluída."
                : exception.getReason();
        return problem(exception.getStatusCode(), title(exception.getStatusCode()), detail);
    }

    private static ProblemDetail problem(HttpStatusCode status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }

    private static String title(HttpStatusCode status) {
        if (status.value() == 400) return "Dados inválidos";
        if (status.value() == 401) return "Não autenticado";
        if (status.value() == 403) return "Acesso negado";
        if (status.value() == 404) return "Recurso não encontrado";
        if (status.value() == 409) return "Conflito";
        if (status.value() == 429) return "Limite de tentativas excedido";
        return "Não foi possível concluir a solicitação";
    }

    private static String validationMessage(String code) {
        if (code == null) return "valor inválido.";
        return switch (code) {
            case "NotBlank", "NotEmpty" -> "é obrigatório.";
            case "NotNull" -> "é obrigatório.";
            case "Email" -> "deve ser um e-mail válido.";
            case "Size" -> "está fora do tamanho permitido.";
            case "Pattern" -> "está em formato inválido.";
            case "Positive", "PositiveOrZero", "DecimalMin", "Min" -> "está abaixo do mínimo permitido.";
            case "Max", "DecimalMax" -> "excede o limite permitido.";
            case "Past", "PastOrPresent", "Future", "FutureOrPresent" -> "a data informada não é válida.";
            default -> "tem valor inválido.";
        };
    }
}
