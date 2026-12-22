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

import com.sun.net.httpserver.HttpServer;
import org.eclipse.dataspacetck.core.system.ConsoleMonitor;
import org.eclipse.dataspacetck.core.system.DefaultCallbackEndpoint;
import org.eclipse.dataspacetck.dps.system.client.http.HttpDataPlaneClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the messages that the TCK, acting as the control plane, sends to a data plane under test.
 */
class DataPlaneSignalingPipelineTest {

    private static final String TEST_METADATA = "{\"source\":{\"type\":\"test\",\"size\":3}}";
    private static final String DEFAULT_METADATA = "{\"default\":true}";

    private final ObjectMapper mapper = new ObjectMapper();
    private final List<JsonNode> receivedMessages = new CopyOnWriteArrayList<>();
    private final List<JsonNode> startedNotifications = new CopyOnWriteArrayList<>();
    private HttpServer dataPlane;
    private volatile int startStatus = 200;

    @BeforeEach
    void startDataPlane() throws IOException {
        dataPlane = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        respondWithState("/dataflows/prepare", "PREPARED");
        respondWithState("/dataflows/start", "STARTED");
        dataPlane.createContext("/dataflows/", exchange -> {
            try (exchange) {
                startedNotifications.add(mapper.readTree(exchange.getRequestBody().readAllBytes()));
                exchange.sendResponseHeaders(200, -1);
            }
        });
        dataPlane.start();
    }

    @AfterEach
    void stopDataPlane() {
        dataPlane.stop(0);
    }

    @Test
    void prepare_sendsConfiguredMetadata() {
        var message = send(null, p -> p.sendDataFlowPrepareMessage("agreement", "dataset", "http-push", TEST_METADATA));

        assertThat(DpsMessage.DataFlowPrepareMessage.getValidator().validate(message)).isEmpty();
        assertThat(message.get("metadata")).isEqualTo(mapper.readTree(TEST_METADATA));
    }

    @Test
    void start_sendsConfiguredMetadata() {
        var message = send(null, p -> p.sendDataFlowStartMessage("agreement", "dataset", "http-pull", TEST_METADATA));

        assertThat(DpsMessage.DataFlowStartMessage.getValidator().validate(message)).isEmpty();
        assertThat(message.get("metadata")).isEqualTo(mapper.readTree(TEST_METADATA));
    }

    @Test
    void startWithDataAddress_sendsConfiguredMetadata() {
        var message = send(null, p -> p.sendDataFlowStartMessageWithDataAddress("agreement", "dataset", "http-push", "endpoint-type", TEST_METADATA));

        assertThat(message.get("metadata")).isEqualTo(mapper.readTree(TEST_METADATA));
        assertThat(message.has("dataAddress")).isTrue();
    }

    @Test
    void startWithDataAddress_sendsConfiguredEndpointType() {
        var message = send(null, p -> p.sendDataFlowStartMessageWithDataAddress("agreement", "dataset", "http-push", "endpoint-type", null));

        assertThat(message.get("dataAddress").get("endpointType").asString()).isEqualTo("endpoint-type");
    }

    @Test
    void emptyMetadataIsSent_whenNotConfigured() {
        var message = send(null, p -> p.sendDataFlowStartMessage("agreement", "dataset", "http-pull", null));

        assertThat(message.get("metadata")).isEqualTo(mapper.createObjectNode());
    }

    @Test
    void withoutMetadata_omitsTheFieldEvenWhenDefaultIsConfigured() {
        var start = send(DEFAULT_METADATA, p -> p.sendDataFlowStartMessageWithoutMetadata("agreement", "dataset", "http-pull"));
        assertThat(start.has("metadata")).isFalse();
        assertThat(DpsMessage.DataFlowStartMessage.getValidator().validate(start)).isEmpty();

        receivedMessages.clear();
        var prepare = send(DEFAULT_METADATA, p -> p.sendDataFlowPrepareMessageWithoutMetadata("agreement", "dataset", "http-pull"));
        assertThat(prepare.has("metadata")).isFalse();
        assertThat(DpsMessage.DataFlowPrepareMessage.getValidator().validate(prepare)).isEmpty();
    }

    @Test
    void defaultMetadataIsSent_whenTestMetadataIsNotConfigured() {
        var message = send(DEFAULT_METADATA, p -> p.sendDataFlowStartMessage("agreement", "dataset", "http-pull", null));

        assertThat(message.get("metadata")).isEqualTo(mapper.readTree(DEFAULT_METADATA));
    }

    @Test
    void testMetadataReplacesTheDefault() {
        var message = send(DEFAULT_METADATA, p -> p.sendDataFlowStartMessage("agreement", "dataset", "http-pull", TEST_METADATA));

        assertThat(message.get("metadata")).isEqualTo(mapper.readTree(TEST_METADATA));
    }

    @Test
    void fails_whenMetadataIsNotJsonObject() {
        assertThatThrownBy(() -> send(null, p -> p.sendDataFlowStartMessage("agreement", "dataset", "http-pull", "[1]")))
                .hasStackTraceContaining("must be a JSON object");
        assertThatThrownBy(() -> send(null, p -> p.sendDataFlowStartMessage("agreement", "dataset", "http-pull", "{invalid")))
                .hasStackTraceContaining("not valid JSON");
        assertThat(receivedMessages).isEmpty();
    }

    @Test
    void startWithoutMetadata_acceptsClientError() {
        startStatus = 400;

        var message = send(null, p -> p.sendDataFlowStartMessageWithoutMetadata("agreement", "dataset", "http-pull")
                .thenWaitForDataFlowToBeStartedOrRejected());

        assertThat(message.has("metadata")).isFalse();
    }

    @Test
    void startWithoutMetadata_failsOnServerError() {
        startStatus = 500;

        assertThatThrownBy(() -> send(null, p -> p.sendDataFlowStartMessageWithoutMetadata("agreement", "dataset", "http-pull")
                .thenWaitForDataFlowToBeStartedOrRejected()))
                .hasMessageContaining("HTTP 500");
    }

    @Test
    void startWithMetadata_failsOnClientError() {
        startStatus = 400;

        assertThatThrownBy(() -> send(null, p -> p.sendDataFlowStartMessage("agreement", "dataset", "http-pull", TEST_METADATA)))
                .hasMessageContaining("HTTP 400");
    }

    @Test
    void startedNotification_sendsConfiguredDataAddress() {
        var dataAddress = """
                {"@type":"DataAddress","endpointType":"custom","endpoint":"custom://source","endpointProperties":[{"name":"key","value":"value"}]}
                """;

        var notification = sendStartedNotification(dataAddress);

        assertThat(notification.get("dataAddress")).isEqualTo(mapper.readTree(dataAddress));
    }

    @Test
    void startedNotification_sendsHttpPullDataAddress_whenNotConfigured() {
        for (var notConfigured : new String[]{null, " "}) {
            startedNotifications.clear();
            receivedMessages.clear();

            var dataAddress = sendStartedNotification(notConfigured).get("dataAddress");

            assertThat(dataAddress.get("endpointType").asString()).isEqualTo(HttpDataAddresses.HTTP_PULL);
            assertThat(dataAddress.get("endpoint").asString()).startsWith("https://");
        }
    }

    @Test
    void startedNotification_fails_whenDataAddressIsNotJsonObject() {
        assertThatThrownBy(() -> sendStartedNotification("[1]")).hasStackTraceContaining("dataAddress must be a JSON object");
        assertThatThrownBy(() -> sendStartedNotification("{invalid")).hasStackTraceContaining("dataAddress is not valid JSON");
        assertThat(startedNotifications).isEmpty();
    }

    private JsonNode sendStartedNotification(String dataAddress) {
        send(null, p -> p.sendDataFlowPrepareMessage("agreement", "dataset", "http-pull", null)
                .sendDataFlowStartedNotificationWithDataAddress(dataAddress));
        assertThat(startedNotifications).hasSize(1);
        return startedNotifications.get(0);
    }

    private JsonNode send(String defaultMetadata, UnaryOperator<DataPlaneSignalingPipeline> stage) {
        var monitor = new ConsoleMonitor(false, false);
        var endpoint = DefaultCallbackEndpoint.Builder.newInstance().address("http://localhost").build();
        var client = new HttpDataPlaneClient("participant", "counterparty", "http://localhost:" + dataPlane.getAddress().getPort(),
                monitor, mapper, "authorization", null);
        stage.apply(new DataPlaneSignalingPipeline(client, endpoint, monitor, 1, mapper, defaultMetadata)).execute();
        assertThat(receivedMessages).hasSize(1);
        return receivedMessages.get(0);
    }

    private void respondWithState(String path, String state) {
        dataPlane.createContext(path, exchange -> {
            try (exchange) {
                var message = mapper.readTree(exchange.getRequestBody().readAllBytes());
                receivedMessages.add(message);
                var response = mapper.writeValueAsBytes(Map.of("dataFlowId", message.get("dataFlowId").asString(), "state", state));
                exchange.sendResponseHeaders(path.endsWith("/start") ? startStatus : 200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
    }
}
