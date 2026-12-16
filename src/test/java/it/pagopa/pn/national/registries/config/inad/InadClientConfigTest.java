package it.pagopa.pn.national.registries.config.inad;

import it.pagopa.pn.national.registries.config.CustomRetryConfig;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.generated.openapi.msclient.inad.v1.api.ApiEstrazioniMultipleApi;
import it.pagopa.pn.national.registries.generated.openapi.msclient.inad.v1.api.ApiEstrazioniMultipleApi;
import it.pagopa.pn.national.registries.generated.openapi.msclient.inad.v1.api.ApiEstrazioniPuntualiApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.web.reactive.function.client.*;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
class InadClientConfigTest {

    @Mock
    private WebClient.Builder webClientBuilder;

    @Mock
    private WebClient webClient;

    private InadClientConfig inadClientConfig;
    private NationalRegistriesConfig nationalRegistriesConfig;

    private InadClientConfig createConfig() {
        NationalRegistriesConfig nationalRegistriesConfig = new NationalRegistriesConfig();
        nationalRegistriesConfig.getInad().setBaseUrl("http://example.com");
        return new InadClientConfig(new CustomRetryConfig(1), nationalRegistriesConfig);
    }

    @Test
    void apiEstrazioniPuntualiApi_ShouldReturnValidApiInstance_WhenBasePathIsProvided() {
        ApiEstrazioniPuntualiApi result = createConfig().apiEstrazioniPuntualiApi();
        assertNotNull(result, "Expected a non-null ApiEstrazioniPuntualiApi instance");
    }

    @Test
    void apiEstrazioniPuntualiApi_ShouldConfigureApiClientWithProvidedBasePath() {
        ApiEstrazioniPuntualiApi api = createConfig().apiEstrazioniPuntualiApi();
        assertEquals("http://example.com", api.getApiClient().getBasePath());
    }

    @Test
    void apiEstrazioniMultipleApi_ShouldConfigureApiClientWithProvidedBasePath() {
        ApiEstrazioniMultipleApi api = createConfig().apiEstrazioniMultipleApi();
        assertEquals("http://example.com", api.getApiClient().getBasePath());
    }

    @Test
    void testBuildRetryExchangeFilterFunction() {
        ExchangeFunction exchangeFunction = mock(ExchangeFunction.class);
        ClientRequest clientRequest = mock(ClientRequest.class);
        ClientResponse clientResponse = mock(ClientResponse.class);

        when(clientResponse.statusCode()).thenReturn(HttpStatus.INTERNAL_SERVER_ERROR);
        when(exchangeFunction.exchange(any(ClientRequest.class))).thenReturn(Mono.just(clientResponse));
        when(clientResponse.createException()).thenReturn(Mono.error(new RuntimeException("Test Exception")));

        ExchangeFilterFunction filterFunction = createConfig().buildRetryExchangeFilterFunction();

        StepVerifier.create(filterFunction.filter(clientRequest, exchangeFunction))
                .expectError(RuntimeException.class)
                .verify();

        verify(exchangeFunction, times(1)).exchange(any(ClientRequest.class));
    }
}
