
package it.pagopa.pn.national.registries.config.inad;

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

class InadClientConfigRetryTest {

    private static final int MAX_RETRY_ATTEMPTS = 3;
    private static final int EXPECTED_HTTP_REQUESTS =
            MAX_RETRY_ATTEMPTS + 1;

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

            exchange.sendResponseHeaders(503, -1);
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
    void everyInadClientShouldNotExceedMaxRetries() {

        NationalRegistriesConfig nationalRegistriesConfig =
                new NationalRegistriesConfig();

        NationalRegistriesConfig.Inad inad =
                new NationalRegistriesConfig.Inad();

        inad.setBaseUrl(baseUrl);
        nationalRegistriesConfig.setInad(inad);

        nationalRegistriesConfig.setCustomRetryMaxAttempts(
                MAX_RETRY_ATTEMPTS
        );

        CustomRetryConfig customRetryConfig =
                new CustomRetryConfig(nationalRegistriesConfig);

        InadClientConfig config = new InadClientConfig(
                customRetryConfig,
                nationalRegistriesConfig
        );

        Map<String, WebClient> webClients =
                new LinkedHashMap<>();

        webClients.put(
                "ApiEstrazioniPuntualiApi",
                config.apiEstrazioniPuntualiApi()
                        .getApiClient()
                        .getWebClient()
        );

        webClients.put(
                "ApiEstrazioniMultipleApi",
                config.apiEstrazioniMultipleApi()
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
                                    .ServiceUnavailable.class
                    )
                    .verify();

            int actualAttempts =
                    requests.get() - requestsBefore;

            assertEquals(
                    EXPECTED_HTTP_REQUESTS,
                    actualAttempts,
                    "Unexpected number of HTTP requests for "
                            + clientName
                            + ". Expected "
                            + EXPECTED_HTTP_REQUESTS
                            + " but got "
                            + actualAttempts
            );
        }
    }
}
