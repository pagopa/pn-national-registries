package it.pagopa.pn.national.registries.client.agenziaentrate;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import io.netty.handler.ssl.SslContext;
import it.pagopa.pn.commons.exceptions.PnInternalException;
import it.pagopa.pn.national.registries.client.SecureWebClientUtils;
import it.pagopa.pn.national.registries.model.TrustData;
import it.pagopa.pn.national.registries.service.PnNationalRegistriesSecretService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.web.reactive.function.client.WebClient;

import javax.net.ssl.SSLException;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(SpringExtension.class)
class AdELegalWebClientTest {
    @MockitoBean
    SecureWebClientUtils secureWebClientUtils;
    @MockitoBean
    PnNationalRegistriesSecretService pnNationalRegistriesSecretService;


    private AdELegalWebClient adELegalWebClient() {
        var config = new NationalRegistriesConfig();
        var ade = new NationalRegistriesConfig.Ade();
        ade.setLegalBaseUrl("basePath");
        ade.setLegalTrustSecret("secret");
        config.setAde(ade);
        return new AdELegalWebClient(config, secureWebClientUtils, pnNationalRegistriesSecretService);
    }

    @Test
    void testInit() throws SSLException {
        AdELegalWebClient adELegalWebClient = adELegalWebClient();

        TrustData trustData = mock(TrustData.class);

        when(pnNationalRegistriesSecretService.getTrustedCertFromSecret("secret")).thenReturn(trustData);
        when(secureWebClientUtils.getSslContext(any(), any())).thenReturn(mock(SslContext.class));

        WebClient webClient1 = adELegalWebClient.init();
        assertNotNull(webClient1);
    }

    @Test
    void testInitException() throws SSLException {
        AdELegalWebClient adELegalWebClient = adELegalWebClient();

        TrustData trustData = mock(TrustData.class);

        when(pnNationalRegistriesSecretService.getTrustedCertFromSecret("secret")).thenReturn(trustData);
        when(secureWebClientUtils.getSslContext(any(), any())).thenThrow(SSLException.class);

        assertThrows(PnInternalException.class, adELegalWebClient::init);
    }
}
