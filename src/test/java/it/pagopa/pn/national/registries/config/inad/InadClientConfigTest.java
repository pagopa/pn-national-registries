
package it.pagopa.pn.national.registries.config.inad;

import it.pagopa.pn.national.registries.config.CustomRetryConfig;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.generated.openapi.msclient.inad.v1.api.ApiEstrazioniMultipleApi;
import it.pagopa.pn.national.registries.generated.openapi.msclient.inad.v1.api.ApiEstrazioniPuntualiApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class InadClientConfigTest {

    private static final String BASE_URL = "http://example.com";
    private static final int MAX_RETRY_ATTEMPTS = 3;

    private InadClientConfig inadClientConfig;

    @BeforeEach
    void setUp() {

        NationalRegistriesConfig nationalRegistriesConfig =
                new NationalRegistriesConfig();

        NationalRegistriesConfig.Inad inad =
                new NationalRegistriesConfig.Inad();

        inad.setBaseUrl(BASE_URL);
        nationalRegistriesConfig.setInad(inad);

        nationalRegistriesConfig.setCustomRetryMaxAttempts(
                MAX_RETRY_ATTEMPTS
        );

        CustomRetryConfig customRetryConfig =
                new CustomRetryConfig(nationalRegistriesConfig);

        inadClientConfig = new InadClientConfig(
                customRetryConfig,
                nationalRegistriesConfig
        );
    }

    @Test
    void apiEstrazioniPuntualiApi_ShouldReturnValidApiInstance() {

        ApiEstrazioniPuntualiApi result =
                inadClientConfig.apiEstrazioniPuntualiApi();

        assertNotNull(
                result,
                "Expected a non-null ApiEstrazioniPuntualiApi instance"
        );
    }

    @Test
    void apiEstrazioniPuntualiApi_ShouldConfigureApiClientWithProvidedBasePath() {

        ApiEstrazioniPuntualiApi api =
                inadClientConfig.apiEstrazioniPuntualiApi();

        assertEquals(
                BASE_URL,
                api.getApiClient().getBasePath()
        );
    }

    @Test
    void apiEstrazioniMultipleApi_ShouldConfigureApiClientWithProvidedBasePath() {

        ApiEstrazioniMultipleApi api =
                inadClientConfig.apiEstrazioniMultipleApi();

        assertEquals(
                BASE_URL,
                api.getApiClient().getBasePath()
        );
    }

    @Test
    void testBuildRetryExchangeFilterFunction() {

        AtomicInteger attempts = new AtomicInteger();

        ExchangeFunction exchangeFunction = request ->
                Mono.defer(() -> {
                    attempts.incrementAndGet();

                    return Mono.just(
                            ClientResponse.create(HttpStatus.OK)
                                    .body("OK")
                                    .build()
                    );
                });

        ExchangeFilterFunction filterFunction =
                inadClientConfig.buildRetryExchangeFilterFunction();

        assertNotNull(filterFunction);

        ClientRequest clientRequest = ClientRequest
                .create(
                        org.springframework.http.HttpMethod.GET,
                        java.net.URI.create(BASE_URL + "/test")
                )
                .build();

        StepVerifier.create(
                        filterFunction.filter(
                                clientRequest,
                                exchangeFunction
                        )
                )
                .assertNext(response ->
                        assertEquals(
                                HttpStatus.OK,
                                response.statusCode()
                        )
                )
                .verifyComplete();

        assertEquals(1, attempts.get());
    }
}
