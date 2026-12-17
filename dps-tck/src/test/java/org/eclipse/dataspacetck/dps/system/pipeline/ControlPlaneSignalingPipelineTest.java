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

package org.eclipse.dataspacetck.dps.system.pipeline;

import org.eclipse.dataspacetck.core.api.system.HandlerResponse;
import org.eclipse.dataspacetck.core.system.ConsoleMonitor;
import org.eclipse.dataspacetck.core.system.DefaultCallbackEndpoint;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the TCK, acting as the data plane for a control plane under test, answers the signals that require a
 * {@code DataFlowStatusMessage} with one that is valid against the specification's schema.
 */
class ControlPlaneSignalingPipelineTest {

    private static final String DATA_FLOW_ID = "flow-1";

    private final ObjectMapper mapper = new ObjectMapper();
    private final DefaultCallbackEndpoint endpoint = DefaultCallbackEndpoint.Builder.newInstance()
            .address("http://localhost")
            .build();
    private final ControlPlaneSignalingPipeline pipeline = new ControlPlaneSignalingPipeline(null, null, endpoint,
            new ConsoleMonitor(false, false), 1000, mapper);

    @Test
    void prepare_respondsWithDataFlowStatusMessage() {
        var response = send(pipeline.expectDataFlowPrepareMessage(), "/dataflows/prepare", dataFlowMessage());

        assertDataFlowStatusMessage(response, 200, "PREPARED");
    }

    @Test
    void start_respondsWithDataFlowStatusMessage() {
        var response = send(pipeline.expectDataFlowStartMessage(), "/dataflows/start", dataFlowMessage());

        assertDataFlowStatusMessage(response, 200, "STARTED");
    }

    @Test
    void resume_respondsWithDataFlowStatusMessage() {
        var response = send(pipeline.expectDataFlowResumeMessage(), "/dataflows/" + DATA_FLOW_ID + "/resume",
                Map.of("messageId", "message-1"));

        assertDataFlowStatusMessage(response, 200, "STARTED");
    }

    @Test
    void asyncPrepare_respondsWithDataFlowStatusMessage() {
        var response = send(pipeline.expectDataFlowPrepareMessageAsync(), "/dataflows/prepare", dataFlowMessage());

        assertDataFlowStatusMessage(response, 202, "PREPARING");
    }

    @Test
    void asyncStart_respondsWithDataFlowStatusMessage() {
        var response = send(pipeline.expectDataFlowStartMessageAsync(), "/dataflows/start", dataFlowMessage());

        assertDataFlowStatusMessage(response, 202, "STARTING");
    }

    private HandlerResponse send(ControlPlaneSignalingPipeline pipeline, String path, Map<String, Object> message) {
        var response = new AtomicReference<HandlerResponse>();
        pipeline.then(() -> response.set(dispatch(path, mapper.writeValueAsString(message)))).execute();
        return response.get();
    }

    /**
     * Dispatches a request through the TCK callback endpoint, as its HTTP server does.
     */
    private HandlerResponse dispatch(String path, String body) {
        assertThat(endpoint.handlesPath(path)).as("handler registered for " + path).isTrue();
        return endpoint.apply(path, Map.of(), new ByteArrayInputStream(body.getBytes(UTF_8)));
    }

    private void assertDataFlowStatusMessage(HandlerResponse response, int code, String state) {
        assertThat(response).isNotNull();
        assertThat(response.code()).as(response.result()).isEqualTo(code);

        var body = mapper.readTree(response.result());
        assertThat(DpsMessage.DataFlowStatusMessage.getValidator().validate(body)).isEmpty();
        assertThat(body.get("dataFlowId").asString()).isEqualTo(DATA_FLOW_ID);
        assertThat(body.get("state").asString()).isEqualTo(state);
    }

    private Map<String, Object> dataFlowMessage() {
        return Map.of(
                "messageId", "message-1",
                "participantId", "participant",
                "counterPartyId", "counterparty",
                "dataspaceContext", "dataspace",
                "dataFlowId", DATA_FLOW_ID,
                "agreementId", "agreement",
                "datasetId", "dataset",
                "profile", "HttpData-PULL",
                "claims", Map.of()
        );
    }
}
