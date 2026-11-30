package it.pagopa.pn.national.registries.config.adelegal;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;


import static org.junit.jupiter.api.Assertions.assertEquals;

@ExtendWith(MockitoExtension.class)
class AdeLegalSecretConfigTest {

    @Test
    void testConstructor() {
        var config = new NationalRegistriesConfig();
        var ade = new NationalRegistriesConfig.Ade();
        ade.setAuth("auth");
        ade.setLegalTrustSecret("trust");
        config.setAde(ade);
        var secrets = new AdeLegalSecretConfig(config);
        assertEquals("auth", secrets.getAuthChannelData());
        assertEquals("trust", secrets.getTrustData());
    }
}
