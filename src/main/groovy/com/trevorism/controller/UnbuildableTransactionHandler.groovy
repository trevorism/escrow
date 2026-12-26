package com.trevorism.controller

import com.trevorism.model.ErrorResponse
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.annotation.Produces
import io.micronaut.http.server.exceptions.ExceptionHandler
import jakarta.inject.Singleton
import org.slf4j.Logger
import org.slf4j.LoggerFactory

@Produces
@Singleton
class UnbuildableTransactionHandler implements ExceptionHandler<IllegalStateException, HttpResponse<ErrorResponse>> {

    private static final Logger log = LoggerFactory.getLogger(UnbuildableTransactionHandler)

    @Override
    HttpResponse<ErrorResponse> handle(HttpRequest request, IllegalStateException exception) {
        log.warn("Could not build a transaction for {}: {}", request.path, exception.message)
        return HttpResponse.status(HttpStatus.UNPROCESSABLE_ENTITY).body(new ErrorResponse(exception.message))
    }
}
