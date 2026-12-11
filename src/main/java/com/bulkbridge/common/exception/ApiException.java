package com.bulkbridge.common.exception;

import com.bulkbridge.common.message.MessageCode;
import java.util.UUID;
import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {
    public final HttpStatus status;
    public final MessageCode code;
    public final UUID jobId;

    public ApiException(HttpStatus status, MessageCode code) {
        this(status, code, null);
    }

    public ApiException(HttpStatus status, MessageCode code, UUID jobId) {
        super(code.getDefaultMessage());
        this.status = status;
        this.code = code;
        this.jobId = jobId;
    }
}
