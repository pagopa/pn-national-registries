package it.pagopa.pn.national.registries.config.inad;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InadSecretConfigTest {

    @Test
    void getInadSecretConfigTest() {
        var config = new NationalRegistriesConfig();
        var inad = new NationalRegistriesConfig.Inad();
        inad.setPdndClientSecret("pdnd");
        config.setInad(inad);
        var secrets = new InadSecretConfig(config);
        assertEquals("pdnd", secrets.getPdndSecret());
    }

}
