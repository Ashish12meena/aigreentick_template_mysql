package com.apargo.services.template.common.exception;

import com.apargo.services.template.common.error.ErrorCode;

/**
 * A request parameter that bean validation cannot check on its own (a period, a date range, a
 * time zone). HTTP 422 {@code VALIDATION_FAILED}; the message starts with the field name.
 */
public class InvalidRequestException extends BaseApplicationException {

    public InvalidRequestException(String message) {
        super(ErrorCode.VALIDATION_FAILED, message);
    }
}
