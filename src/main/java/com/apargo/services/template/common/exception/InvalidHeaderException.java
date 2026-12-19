package com.apargo.services.template.common.exception;

import com.apargo.services.template.common.error.ErrorCode;

/** A tenancy header is missing or malformed (400), as when Spring finds a required one missing. */
public class InvalidHeaderException extends BaseApplicationException {

    public InvalidHeaderException(String message) {
        super(ErrorCode.BAD_REQUEST, message);
    }
}
