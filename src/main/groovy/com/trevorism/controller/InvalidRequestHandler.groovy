package com.trevorism.controller

import com.trevorism.model.ErrorResponse
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.annotation.Produces
import io.micronaut.http.server.exceptions.ExceptionHandler
import jakarta.inject.Singleton
import org.slf4j.Logger
import org.slf4j.LoggerFactory

@Produces
@Singleton
class InvalidRequestHandler implements ExceptionHandler<IllegalArgumentException, HttpResponse<ErrorResponse>> {

    private static final Logger log = LoggerFactory.getLogger(InvalidRequestHandler)

    @Override
    HttpResponse<ErrorResponse> handle(HttpRequest request, IllegalArgumentException exception) {
        log.info("Rejecting {}: {}", request.path, exception.message)
        return HttpResponse.badRequest(new ErrorResponse(exception.message))
    }
}
