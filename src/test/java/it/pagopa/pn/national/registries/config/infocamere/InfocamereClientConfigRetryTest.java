
package it.pagopa.pn.national.registries.config.infocamere;

import com.sun.net.httpserver.HttpServer;
import it.pagopa.pn.national.registries.config.CustomRetryConfig;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InfocamereClientConfigRetryTest {

    private static final int MAX_RETRY_ATTEMPTS = 3;

    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private String baseUrl;

    @BeforeEach
    void startServer() throws IOException {
        requests.set(0);

        server = HttpServer.create(
                new InetSocketAddress("localhost", 0), 0
        );

        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });

        server.start();

        baseUrl = "http://localhost:" +
                server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void everyInfocamereClientShouldNotExceedMaxRetries() {

        NationalRegistriesConfig properties =
                new NationalRegistriesConfig();

        properties.setCustomRetryMaxAttempts(MAX_RETRY_ATTEMPTS);

        NationalRegistriesConfig.Infocamere infocamere =
                new NationalRegistriesConfig.Infocamere();

        infocamere.setBaseUrl(baseUrl);
        properties.setInfocamere(infocamere);

        CustomRetryConfig retryConfig =
                new CustomRetryConfig(properties);

        InfocamereClientConfig config =
                new InfocamereClientConfig(
                        retryConfig,
                        properties
                );

        Map<String, WebClient> webClients =
                new LinkedHashMap<>();

        webClients.put(
                "AuthenticationApi",
                config.authenticationApi()
                        .getApiClient()
                        .getWebClient()
        );

        webClients.put(
                "LegalRepresentationApi",
                config.legalRepresentationApi()
                        .getApiClient()
                        .getWebClient()
        );

        webClients.put(
                "SedeApi",
                config.sedeApi()
                        .getApiClient()
                        .getWebClient()
        );

        webClients.put(
                "LegalRepresentativeApi",
                config.legalRepresentativeApi()
                        .getApiClient()
                        .getWebClient()
        );

        for (Map.Entry<String, WebClient> entry :
                webClients.entrySet()) {

            String clientName = entry.getKey();
            WebClient webClient = entry.getValue();

            int requestsBefore = requests.get();

            StepVerifier.create(
                            webClient.get()
                                    .uri(baseUrl)
                                    .retrieve()
                                    .bodyToMono(String.class)
                    )
                    .expectError(
                            WebClientResponseException
                                    .InternalServerError.class
                    )
                    .verify();

            int actualAttempts =
                    requests.get() - requestsBefore;

            assertEquals(
                    MAX_RETRY_ATTEMPTS + 1,
                    actualAttempts,
                    "Unexpected number of HTTP requests for "
                            + clientName
            );
        }
    }
}
