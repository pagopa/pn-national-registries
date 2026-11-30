package it.pagopa.pn.national.registries.config.adecheckcf;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ExtendWith(MockitoExtension.class)
class CheckCfSecretConfigTest {

    @Test
    void getCheckCfSecretConfigTest() {
        var config = new NationalRegistriesConfig();
        var ade = new NationalRegistriesConfig.Ade();
        ade.setAuth("auth");
        ade.setCheckCfPdndClientSecret("pdnd");
        ade.setCheckCfTrustSecret("trust");
        config.setAde(ade);
        var secrets = new CheckCfSecretConfig(config);
        assertEquals("auth", secrets.getAuthChannelData());
        assertEquals("pdnd", secrets.getPdndSecret());
        assertEquals("trust", secrets.getTrustData());
    }

}
