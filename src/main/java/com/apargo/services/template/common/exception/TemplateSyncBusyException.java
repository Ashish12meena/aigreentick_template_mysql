package com.apargo.services.template.common.exception;

import com.apargo.services.template.common.error.ErrorCode;

/** A sync could not be queued: every sync thread is busy and the queue is full. */
public class TemplateSyncBusyException extends BaseApplicationException {

    public TemplateSyncBusyException(String message, Throwable cause) {
        super(ErrorCode.TEMPLATE_SYNC_BUSY, message, cause);
    }
}
