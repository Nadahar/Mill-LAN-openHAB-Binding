/*
 * Mill LAN Binding, an add-on for openHAB for controlling Mill devices which
 * exposes a local REST API. Copyright (c) 2024 Nadahar
 *
 * See the NOTICE file(s) distributed with this work for additional
 * information.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.milllan.internal.http;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.client.ContentResponse;
import org.eclipse.jetty.client.HttpClient;
import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.client.StringRequestContent;
import org.eclipse.jetty.http.HttpField;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.http.HttpMethod;
import org.eclipse.jetty.util.ssl.SslContextFactory.Client;
import org.openhab.binding.milllan.internal.exception.MillException;
import org.openhab.core.io.net.http.HttpClientFactory;
import org.openhab.core.thing.ThingStatusDetail;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


/**
 * This class manages the {@link HttpClient}.
 *
 * @author Nadahar - Initial contribution
 */
@NonNullByDefault
@Component(service = {MillHTTPClientProvider.class})
public class MillHTTPClientProvider {

    private final Logger logger = LoggerFactory.getLogger(MillHTTPClientProvider.class);

    private final HttpClient httpClient;

    /**
     * Creates a new instance and creates and starts a new {@link HttpClient}.
     *
     * @param httpClientFactory the {@link HttpClientFactory} to use.
     * @throws IllegalStateException If the {@link HttpClient} fails to start.
     */
    @Activate
    public MillHTTPClientProvider(@Reference HttpClientFactory httpClientFactory) {
        this.httpClient = httpClientFactory.createHttpClient("mill-lan-binding", new Client.Client(true));
        try {
            httpClient.start();
        } catch (Exception e) {
            logger.error("Failed to start HTTP client: {}", e.getMessage());
            throw new IllegalStateException("Could not create HttpClient", e);
        }
    }

    /**
     * Stops the {@link HttpClient}.
     */
    @Deactivate
    public void deactivate() {
        try {
            httpClient.stop();
        } catch (Exception e) {
            logger.warn("Failed to stop Mill LAN HTTP client: {}", e.getMessage());
        }
    }

    /**
     * Sends a {@code HTTP} request using the specified parameters and returns the response.
     *
     * @param uri the {@link URI} to contact.
     * @param method the {@link HttpMethod} to use.
     * @param headers the {@code HTTP} headers or {@code null}.
     * @param content the body content or {@code null}.
     * @param contentType the {@code Content-Type}. Ignored if {@code content} is {@code null}.
     * @param timeout the timeout value.
     * @param timeUnit the timeout {@link TimeUnit}.
     * @return The resulting {@link ContentResponse}.
     * @throws MillException If an error occurs during the operation.
     */
    public ContentResponse send(
        URI uri,
        HttpMethod method,
        @Nullable Map<String, String> headers,
        @Nullable String content,
        @Nullable String contentType,
        long timeout,
        @Nullable TimeUnit timeUnit
    ) throws MillException {
        Request request = httpClient.newRequest(uri).method(method).timeout(
            timeout,
            timeUnit == null ? TimeUnit.MILLISECONDS : timeUnit
        );

        if (headers != null) {
            for (Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey().equals(HttpHeader.USER_AGENT.asString())) {
                    request.agent(entry.getValue());
                } else {
                    request.headers(h -> h.put(entry.getKey(), entry.getValue()));
                }
            }
        }

        if (content != null) {
            request.body(new StringRequestContent(contentType, content, StandardCharsets.UTF_8));
        }

        if (logger.isTraceEnabled()) {
            request.onRequestCommit(req -> {
                StringBuilder sb = new StringBuilder(50).append("Sending HTTP ").append(req.getMethod())
                    .append(" request to \"").append(req.getURI()).append('"').append("\n  Headers: ");
                boolean first = true;
                for (HttpField field : req.getHeaders()) {
                    if (first) {
                        first = false;
                    } else {
                        sb.append(", ");
                    }
                    if ("Authentication".equals(field.getName())) {
                        sb.append(field.getName()).append(": xxxxx");
                    } else {
                        sb.append(field.getName()).append(": ").append(field.getValue());
                    }
                }
                if (content != null) {
                    sb.append("\n  Content: ").append(content);
                }
                logger.trace(sb.toString());
            });
        }

        try {
            return request.send();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new MillException(
                "Failed to send request",
                ThingStatusDetail.COMMUNICATION_ERROR,
                "Failed to send request: " + (cause == null ? "" : cause.getMessage()),
                cause
           );
        } catch (InterruptedException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new MillException("Interrupted while sending request", cause);
        } catch (TimeoutException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new MillException(
                "Timed out while trying to communicate",
                ThingStatusDetail.COMMUNICATION_ERROR,
                "Communication timeout",
                cause
           );
        }
    }
}
