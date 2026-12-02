package it.pagopa.pn.national.registries.cache;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.commons.exceptions.PnInternalException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.pdnd.v1.dto.ClientCredentialsResponse;
import it.pagopa.pn.national.registries.model.PdndSecretValue;
import it.pagopa.pn.national.registries.service.TokenProvider;
import net.jodah.expiringmap.ExpiringMap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AccessTokenExpiringMapTest {

    private ExpiringMap<String, AccessTokenCacheEntry> expiringMap;

    @Mock
    private TokenProvider tokenProvider;


    private AccessTokenExpiringMap accessTokenExpiringMap;


    @BeforeAll
    void init() {
        expiringMap = ExpiringMap.builder()
                .variableExpiration()
                .build();
    }

    private AccessTokenExpiringMap createCache(int deadline) {
        var config = new NationalRegistriesConfig();
        var token = new NationalRegistriesConfig.Token();
        token.setDeadline(deadline);
        var pdnd = new NationalRegistriesConfig.Pdnd();
        pdnd.setToken(token);
        config.setPdnd(pdnd);
        var infocamere = new NationalRegistriesConfig.Infocamere();
        infocamere.setToken(token);
        config.setInfocamere(infocamere);
        return new AccessTokenExpiringMap(tokenProvider, config);
    }

    @Test
    void testGetTokenExpiringMapMinor() {
        ClientCredentialsResponse clientCredentialsResponse = new ClientCredentialsResponse();
        clientCredentialsResponse.setExpiresIn(1);

        AccessTokenCacheEntry accessTokenCacheEntry = new AccessTokenCacheEntry("purpose");

        accessTokenExpiringMap = createCache(-5000);

        when(tokenProvider.getTokenPdnd(new PdndSecretValue())).thenReturn(Mono.just(clientCredentialsResponse));

        StepVerifier.create(accessTokenExpiringMap.getPDNDToken("purpose", new PdndSecretValue(), false))
                .expectNext(accessTokenCacheEntry)
                .verifyComplete();

        expiringMap.put("purpose", accessTokenCacheEntry);

        StepVerifier.create(accessTokenExpiringMap.getPDNDToken("purpose", new PdndSecretValue(), false))
                .expectNext(expiringMap.get("purpose"))
                .verifyComplete();
    }

    @Test
    void testGetTokenExpiringMapMajor() {
        ClientCredentialsResponse clientCredentialsResponse = new ClientCredentialsResponse();
        clientCredentialsResponse.setExpiresIn(1);

        AccessTokenCacheEntry accessTokenCacheEntry = new AccessTokenCacheEntry("purpose");

        accessTokenExpiringMap = createCache(5000);

        when(tokenProvider.getTokenPdnd(new PdndSecretValue())).thenReturn(Mono.just(clientCredentialsResponse));

        StepVerifier.create(accessTokenExpiringMap.getPDNDToken("purpose", new PdndSecretValue(), false))
                .expectNext(accessTokenCacheEntry)
                .verifyComplete();

        expiringMap.put("purpose", accessTokenCacheEntry);

        StepVerifier.create(accessTokenExpiringMap.getPDNDToken("purpose", new PdndSecretValue(), false))
                .expectNext(accessTokenCacheEntry)
                .verifyComplete();
    }

    @Test
    void testGetTokenExpiringMapInfoCamere1() {
        AccessTokenCacheEntry accessTokenCacheEntry = new AccessTokenCacheEntry("scope");
        accessTokenCacheEntry.setClientCredentials("eyJhbGciOiJIUzUxMiJ9.eyJhdWQiOiJodHRwczovL2ljYXBpc2NsLmluZm9jYW1lcmUuaXQvaWMvY2Uvd3NwYS93c3BhL3Jlc3QvIiwic3ViIjoiYTdlMTUyY2FjNDYwOTE3ZjMxMjNjYzI0MTBmNWE4ZDIiLCJzY29wZSI6InNlZGUtaW1wcmVzYS1wYSIsImlzcyI6ImE3ZTE1MmNhYzQ2MDkxN2YzMTIzY2MyNDEwZjVhOGQyIiwiZXhwIjo5OTgwNzc3Nzg5LCJpYXQiOjE2ODA3NzcxODksImp0aSI6IjcxZWY5ZmEzLThkMmYtNDAwMi05MTQwLTI2MWFjNmRkNzgyMiJ9.wb9I-1b0YVat0EaRUyY8wHww1Dz6-VuoQsQ-N2S5dArCiawiRsdSypsLPyI5TYh-RTA6-sbp4921vWmUiaNFxg");

        accessTokenExpiringMap = createCache(Integer.MAX_VALUE);
        when(tokenProvider.getTokenInfoCamere("scope")).thenReturn(Mono.just("eyJhbGciOiJIUzUxMiJ9.eyJhdWQiOiJodHRwczovL2ljYXBpc2NsLmluZm9jYW1lcmUuaXQvaWMvY2Uvd3NwYS93c3BhL3Jlc3QvIiwic3ViIjoiYTdlMTUyY2FjNDYwOTE3ZjMxMjNjYzI0MTBmNWE4ZDIiLCJzY29wZSI6InNlZGUtaW1wcmVzYS1wYSIsImlzcyI6ImE3ZTE1MmNhYzQ2MDkxN2YzMTIzY2MyNDEwZjVhOGQyIiwiZXhwIjo5OTgwNzc3Nzg5LCJpYXQiOjE2ODA3NzcxODksImp0aSI6IjcxZWY5ZmEzLThkMmYtNDAwMi05MTQwLTI2MWFjNmRkNzgyMiJ9.wb9I-1b0YVat0EaRUyY8wHww1Dz6-VuoQsQ-N2S5dArCiawiRsdSypsLPyI5TYh-RTA6-sbp4921vWmUiaNFxg"));

        StepVerifier.create(accessTokenExpiringMap.getInfoCamereToken("scope"))
                .expectNext(accessTokenCacheEntry)
                .verifyComplete();

        expiringMap.put("scope", accessTokenCacheEntry);

        StepVerifier.create(accessTokenExpiringMap.getInfoCamereToken("scope"))
                .expectNext(expiringMap.get("scope"))
                .verifyComplete();
    }

    @Test
    void testGetTokenExpiringMapInfoCamere2() {
        AccessTokenCacheEntry accessTokenCacheEntry = new AccessTokenCacheEntry("scope");
        accessTokenCacheEntry.setClientCredentials("eyJhbGciOiJIUzUxMiJ9.eyJhdWQiOiJodHRwczovL2ljYXBpc2NsLmluZm9jYW1lcmUuaXQvaWMvY2Uvd3NwYS93c3BhL3Jlc3QvIiwic3ViIjoiYTdlMTUyY2FjNDYwOTE3ZjMxMjNjYzI0MTBmNWE4ZDIiLCJzY29wZSI6InNlZGUtaW1wcmVzYS1wYSIsImlzcyI6ImE3ZTE1MmNhYzQ2MDkxN2YzMTIzY2MyNDEwZjVhOGQyIiwiZXhwIjo5OTgwNzc3Nzg5LCJpYXQiOjE2ODA3NzcxODksImp0aSI6IjcxZWY5ZmEzLThkMmYtNDAwMi05MTQwLTI2MWFjNmRkNzgyMiJ9.wb9I-1b0YVat0EaRUyY8wHww1Dz6-VuoQsQ-N2S5dArCiawiRsdSypsLPyI5TYh-RTA6-sbp4921vWmUiaNFxg");
        accessTokenExpiringMap = createCache(5000);

        when(tokenProvider.getTokenInfoCamere("scope")).thenReturn(Mono.just("eyJhbGciOiJIUzUxMiJ9.eyJhdWQiOiJodHRwczovL2ljYXBpc2NsLmluZm9jYW1lcmUuaXQvaWMvY2Uvd3NwYS93c3BhL3Jlc3QvIiwic3ViIjoiYTdlMTUyY2FjNDYwOTE3ZjMxMjNjYzI0MTBmNWE4ZDIiLCJzY29wZSI6InNlZGUtaW1wcmVzYS1wYSIsImlzcyI6ImE3ZTE1MmNhYzQ2MDkxN2YzMTIzY2MyNDEwZjVhOGQyIiwiZXhwIjo5OTgwNzc3Nzg5LCJpYXQiOjE2ODA3NzcxODksImp0aSI6IjcxZWY5ZmEzLThkMmYtNDAwMi05MTQwLTI2MWFjNmRkNzgyMiJ9.wb9I-1b0YVat0EaRUyY8wHww1Dz6-VuoQsQ-N2S5dArCiawiRsdSypsLPyI5TYh-RTA6-sbp4921vWmUiaNFxg"));

        StepVerifier.create(accessTokenExpiringMap.getInfoCamereToken("scope"))
                .expectNext(accessTokenCacheEntry)
                .verifyComplete();

        expiringMap.put("scope", accessTokenCacheEntry);

        StepVerifier.create(accessTokenExpiringMap.getInfoCamereToken("scope"))
                .expectNext(accessTokenCacheEntry)
                .verifyComplete();
    }

    @Test
    void testGetTokenExpiringMapInfoCamere3() {
        AccessTokenCacheEntry accessTokenCacheEntry = new AccessTokenCacheEntry("scope");
        accessTokenCacheEntry.setClientCredentials("eyJhbGciOiJIUzUxMiJ9.eyJhdWQiOiJodHRwczovL2ljYXBpc2NsLmluZm9jYW1lcmUuaXQvaWMvY2Uvd3NwYS93c3BhL3Jlc3QvIiwic3ViIjoiYTdlMTUyY2FjNDYwOTE3ZjMxMjNjYzI0MTBmNWE4ZDIiLCJzY29wZSI6InNlZGUtaW1wcmVzYS1wYSIsImlzcyI6ImE3ZTE1MmNhYzQ2MDkxN2YzMTIzY2MyNDEwZjVhOGQyIiwiZXhwIjoxNjgwNzc3Nzg5LCJpYXQiOjE2ODA3NzcxODksImp0aSI6IjcxZWY5ZmEzLThkMmYtNDAwMi05MTQwLTI2MWFjNmRkNzgyMiJ9.HVnHcmcebOnw5y4ziVIZjSz90ZjCvbyyxlFZ4Uq9V1Hka8Add7GQ6qO8BFpF73hvlFFVY-Av-58-OIq312N5oQ");
        accessTokenExpiringMap = createCache(5000);

        when(tokenProvider.getTokenInfoCamere("scope")).thenReturn(Mono.just("eyJhbGciOiJIUzUxMiJ9.eyJhdWQiOiJodHRwczovL2ljYXBpc2NsLmluZm9jYW1lcmUuaXQvaWMvY2Uvd3NwYS93c3BhL3Jlc3QvIiwic3ViIjoiYTdlMTUyY2FjNDYwOTE3ZjMxMjNjYzI0MTBmNWE4ZDIiLCJzY29wZSI6InNlZGUtaW1wcmVzYS1wYSIsImlzcyI6ImE3ZTE1MmNhYzQ2MDkxN2YzMTIzY2MyNDEwZjVhOGQyIiwiZXhwIjoxNjgwNzc3Nzg5LCJpYXQiOjE2ODA3NzcxODksImp0aSI6IjcxZWY5ZmEzLThkMmYtNDAwMi05MTQwLTI2MWFjNmRkNzgyMiJ9.HVnHcmcebOnw5y4ziVIZjSz90ZjCvbyyxlFZ4Uq9V1Hka8Add7GQ6qO8BFpF73hvlFFVY-Av-58-OIq312N5oQ"));

        StepVerifier.create(accessTokenExpiringMap.getInfoCamereToken("scope"))
                .expectError(PnInternalException.class)
                .verify();

        expiringMap.put("scope", accessTokenCacheEntry);

        StepVerifier.create(accessTokenExpiringMap.getInfoCamereToken("scope"))
                .expectNext(accessTokenCacheEntry)
                .verifyComplete();
    }
    /**
     * N15 - prima della soglia lo stesso purpose deve riusare il token senza richiamare il provider.
     */
    @Test
    void getPDNDToken_samePurposeBeforeThreshold_shouldReuseCachedToken() {
        ClientCredentialsResponse response = new ClientCredentialsResponse();
        response.setExpiresIn(3600);
        PdndSecretValue secret = new PdndSecretValue();
        accessTokenExpiringMap = createCache(0);
        when(tokenProvider.getTokenPdnd(secret)).thenReturn(Mono.just(response));

        StepVerifier.create(accessTokenExpiringMap.getPDNDToken("purpose-a", secret, false)).expectNextCount(1).verifyComplete();
        StepVerifier.create(accessTokenExpiringMap.getPDNDToken("purpose-a", secret, false)).expectNextCount(1).verifyComplete();

        verify(tokenProvider).getTokenPdnd(secret);
    }

    /**
     * N15 - purpose differenti devono avere cache isolate e quindi token ottenuti separatamente.
     */
    @Test
    void getPDNDToken_differentPurposes_shouldNotShareCredentials() {
        ClientCredentialsResponse response = new ClientCredentialsResponse();
        response.setExpiresIn(3600);
        PdndSecretValue secret = new PdndSecretValue();
        accessTokenExpiringMap = createCache(0);
        when(tokenProvider.getTokenPdnd(secret)).thenReturn(Mono.just(response));

        StepVerifier.create(accessTokenExpiringMap.getPDNDToken("purpose-a", secret, false)).expectNextCount(1).verifyComplete();
        StepVerifier.create(accessTokenExpiringMap.getPDNDToken("purpose-b", secret, false)).expectNextCount(1).verifyComplete();

        verify(tokenProvider, times(2)).getTokenPdnd(secret);
    }

    /**
     * N15 - quando la durata residua è sotto la soglia il token non deve essere riutilizzato.
     */
    @Test
    void getPDNDToken_atRenewalThreshold_shouldRequestFreshToken() {
        ClientCredentialsResponse response = new ClientCredentialsResponse();
        response.setExpiresIn(1);
        PdndSecretValue secret = new PdndSecretValue();
        accessTokenExpiringMap = createCache(5000);
        when(tokenProvider.getTokenPdnd(secret)).thenReturn(Mono.just(response));

        StepVerifier.create(accessTokenExpiringMap.getPDNDToken("purpose-a", secret, false)).expectNextCount(1).verifyComplete();
        StepVerifier.create(accessTokenExpiringMap.getPDNDToken("purpose-a", secret, false)).expectNextCount(1).verifyComplete();

        verify(tokenProvider, times(2)).getTokenPdnd(secret);
    }

    /**
     * N15 - la modalità ANPR non deve riutilizzare il token PDND tra due invocazioni successive.
     */
    @Test
    void getPDNDToken_anprMode_shouldAlwaysRequestFreshToken() {
        ClientCredentialsResponse response = new ClientCredentialsResponse();
        response.setExpiresIn(3600);
        PdndSecretValue secret = new PdndSecretValue();
        accessTokenExpiringMap = createCache(0);
        when(tokenProvider.getTokenPdnd(secret)).thenReturn(Mono.just(response));

        StepVerifier.create(accessTokenExpiringMap.getPDNDToken("anpr-purpose", secret, true)).expectNextCount(1).verifyComplete();
        StepVerifier.create(accessTokenExpiringMap.getPDNDToken("anpr-purpose", secret, true)).expectNextCount(1).verifyComplete();

        verify(tokenProvider, times(2)).getTokenPdnd(secret);
    }


}
