package com.batchwise;

import java.sql.SQLException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
class Errors {
    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail status(ResponseStatusException e) { return e.getBody(); }

    @ExceptionHandler(DataAccessException.class)
    ProblemDetail database(DataAccessException e) {
        if (e.getMostSpecificCause() instanceof SQLException cause && "BW429".equals(cause.getSQLState()))
            return ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS,"Example storage limit reached.");
        if (e.getMostSpecificCause() instanceof SQLException sql &&
           ("BW409".equals(sql.getSQLState()) || sql.getSQLState().startsWith("23")))
            return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,"Request conflicts with current data or stock.");
        return ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
    }
}
