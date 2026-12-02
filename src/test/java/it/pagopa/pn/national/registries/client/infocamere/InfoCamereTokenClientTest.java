package it.pagopa.pn.national.registries.client.infocamere;

import it.pagopa.pn.commons.exceptions.PnInternalException;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.api.AuthenticationApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InfoCamereTokenClientTest {
    private InfoCamereTokenClient infoCamereTokenClient;

    @Mock
    private InfoCamereJwsGenerator infoCamereJwsGenerator;

    @Mock
    private AuthenticationApi authenticationApi;

    private static final String CLIENT_ID = "test_clientId";

    @BeforeEach
    void setUp() {
        var config = new NationalRegistriesConfig();
        var infocamere = new NationalRegistriesConfig.Infocamere();
        infocamere.setClientId(CLIENT_ID);
        config.setInfocamere(infocamere);
        infoCamereTokenClient = new InfoCamereTokenClient(infoCamereJwsGenerator, config, authenticationApi);
    }
    /**
     * Method under test: {@link InfoCamereTokenClient#getToken(String)}
     */
    @Test
    void testGetToken2(){
        HttpHeaders headers = new HttpHeaders();
        when(infoCamereJwsGenerator.createAuthRest(any()))
                .thenThrow(new WebClientResponseException(400, "Status Text", headers, "AAAAAAAA".getBytes(StandardCharsets.UTF_8), null));
        assertThrows(WebClientResponseException.class, () -> infoCamereTokenClient.getToken("Scope"));
        verify(infoCamereJwsGenerator).createAuthRest(any());
    }

    @Test
    void callGetTokenTest() {
        String scope = "test_scope";
        String jws = "jws";

        when(infoCamereJwsGenerator.createAuthRest(any())).thenReturn(jws);

        when(authenticationApi.getToken(jws, CLIENT_ID)).thenReturn(Mono.just(jws));

        StepVerifier.create(infoCamereTokenClient.getToken(scope))
                .expectNext(jws)
                .verifyComplete();
    }

    public WebClientResponseException buildException() {
        HttpHeaders headers = mock(HttpHeaders.class);
        byte[] testByteArray = new byte[0];
        String test = "test";
        return new WebClientResponseException(test, 500, test, headers, testByteArray, Charset.defaultCharset());
    }

    @Test
    void testGetTokenWebException() {
        String scope = "test_scope";
        String jws = "jws";
        WebClientResponseException ex = buildException();
        when(infoCamereJwsGenerator.createAuthRest(any())).thenReturn(jws);
        when(authenticationApi.getToken(any(), any())).thenReturn(Mono.error(ex));

        StepVerifier.create(infoCamereTokenClient.getToken(scope)).expectError(PnNationalRegistriesException.class).verify();
    }

    @Test
    void testGetTokenWebUnauthorizedException() {
        String scope = "test_scope";
        String jws = "jws";
        when(infoCamereJwsGenerator.createAuthRest(any())).thenReturn(jws);

        WebClientResponseException exception = new WebClientResponseException(HttpStatus.UNAUTHORIZED.value(),
                HttpStatus.UNAUTHORIZED.getReasonPhrase(), null, null, null);
        when(authenticationApi.getToken(any(), any())).thenReturn(Mono.error(exception));

        StepVerifier.create(infoCamereTokenClient.getToken(scope)).expectError(PnInternalException.class).verify();
    }
}
