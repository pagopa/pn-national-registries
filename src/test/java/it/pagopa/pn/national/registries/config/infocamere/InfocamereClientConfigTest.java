
package it.pagopa.pn.national.registries.config.infocamere;

import it.pagopa.pn.national.registries.config.CustomRetryConfig;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class InfocamereClientConfigTest {

    private static final int MAX_RETRIES = 3;
    private static final int MAX_ATTEMPTS = MAX_RETRIES + 1;

    private InfocamereClientConfig createConfig() {

        NationalRegistriesConfig properties =
                new NationalRegistriesConfig();

        properties.setCustomRetryMaxAttempts(MAX_RETRIES);

        NationalRegistriesConfig.Infocamere infocamere =
                new NationalRegistriesConfig.Infocamere();

        infocamere.setBaseUrl("http://localhost");

        properties.setInfocamere(infocamere);

        CustomRetryConfig retryConfig =
                new CustomRetryConfig(properties);

        return new InfocamereClientConfig(
                retryConfig,
                properties
        );
    }

    private WebClient createWebClient(
            ExchangeFunction exchangeFunction) {

        return WebClient.builder()
                .filter(
                        createConfig()
                                .buildRetryExchangeFilterFunction()
                )
                .exchangeFunction(exchangeFunction)
                .build();
    }

    private WebClientResponseException createException(
            int status) {

        return WebClientResponseException.create(
                status,
                "Simulated error",
                new HttpHeaders(),
                new byte[0],
                StandardCharsets.UTF_8
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 502, 503, 504})
    void shouldNotExceedMaxRetries(int status) {

        AtomicInteger attempts = new AtomicInteger();

        ExchangeFunction exchangeFunction = request ->
                Mono.defer(() -> {
                    attempts.incrementAndGet();
                    return Mono.error(createException(status));
                });

        WebClient webClient =
                createWebClient(exchangeFunction);

        assertThrows(
                WebClientResponseException.class,
                () -> webClient.get()
                        .uri("http://localhost/test")
                        .retrieve()
                        .bodyToMono(String.class)
                        .block()
        );

        assertEquals(
                MAX_ATTEMPTS,
                attempts.get(),
                "Il numero di tentativi HTTP non deve superare 4"
        );
    }

    @Test
    void shouldNotRetryOnNonRetryableError() {

        AtomicInteger attempts = new AtomicInteger();

        ExchangeFunction exchangeFunction = request ->
                Mono.defer(() -> {
                    attempts.incrementAndGet();
                    return Mono.error(createException(400));
                });

        WebClient webClient =
                createWebClient(exchangeFunction);

        assertThrows(
                WebClientResponseException.class,
                () -> webClient.get()
                        .uri("http://localhost/test")
                        .retrieve()
                        .bodyToMono(String.class)
                        .block()
        );

        assertEquals(1, attempts.get());
    }

    @Test
    void shouldStopRetryingAfterSuccess() {

        AtomicInteger attempts = new AtomicInteger();

        ExchangeFunction exchangeFunction = request ->
                Mono.defer(() -> {

                    int attempt =
                            attempts.incrementAndGet();

                    if (attempt <= 2) {
                        return Mono.error(
                                createException(503)
                        );
                    }

                    return Mono.just(
                            ClientResponse
                                    .create(HttpStatus.OK)
                                    .body("OK")
                                    .build()
                    );
                });

        WebClient webClient =
                createWebClient(exchangeFunction);

        String response = webClient.get()
                .uri("http://localhost/test")
                .retrieve()
                .bodyToMono(String.class)
                .block();

        assertEquals("OK", response);
        assertEquals(3, attempts.get());
    }

    @Test
    void shouldNotRetryOnFirstAttemptSuccess() {

        AtomicInteger attempts = new AtomicInteger();

        ExchangeFunction exchangeFunction = request -> {
            attempts.incrementAndGet();

            return Mono.just(
                    ClientResponse
                            .create(HttpStatus.OK)
                            .body("OK")
                            .build()
            );
        };

        WebClient webClient =
                createWebClient(exchangeFunction);

        String response = webClient.get()
                .uri("http://localhost/test")
                .retrieve()
                .bodyToMono(String.class)
                .block();

        assertEquals("OK", response);
        assertEquals(1, attempts.get());
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 502, 503, 504})
    void shouldRetryOnRetryableStatus(int status) {

        InfocamereClientConfig config = createConfig();

        assertTrue(
                config.retryCondition(
                        createException(status)
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 404, 422})
    void shouldNotRetryOnNonRetryableStatus(int status) {

        InfocamereClientConfig config = createConfig();

        assertFalse(
                config.retryCondition(
                        createException(status)
                )
        );
    }
}
