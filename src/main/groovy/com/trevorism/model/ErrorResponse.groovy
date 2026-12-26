package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "Why a request could not be served")
class ErrorResponse {

    @Schema(description = "What went wrong, in terms the caller can act on")
    String message

    ErrorResponse() {}

    ErrorResponse(String message) {
        this.message = message
    }
}
