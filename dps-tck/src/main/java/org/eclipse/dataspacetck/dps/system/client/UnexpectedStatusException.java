/*
 *  Copyright (c) 2026 Think-it GmbH
 *
 *  This program and the accompanying materials are made available under the
 *  terms of the Apache License, Version 2.0 which is available at
 *  https://www.apache.org/licenses/LICENSE-2.0
 *
 *  SPDX-License-Identifier: Apache-2.0
 *
 *  Contributors:
 *       Think-it GmbH - initial API and implementation
 *
 */

package org.eclipse.dataspacetck.dps.system.client;

/**
 * Thrown when the system under test answers a DPS message with a non-successful HTTP status.
 */
public class UnexpectedStatusException extends RuntimeException {

    private final int statusCode;

    public UnexpectedStatusException(int statusCode, String message) {
        super(message);
        this.statusCode = statusCode;
    }

    /**
     * Returns {@code true} if the message was rejected as a client error (4xx), {@code false} if the system failed handling it.
     */
    public boolean isClientError() {
        return statusCode >= 400 && statusCode < 500;
    }
}
