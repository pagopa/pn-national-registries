package it.pagopa.pn.national.registries.config.adecheckcf;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class CheckCfSecretConfig {
    private final NationalRegistriesConfig nationalRegistriesConfig;

    public String getPdndSecret() {
        return nationalRegistriesConfig.getAde().getCheckCfPdndClientSecret();
    }

    public String getTrustData() {
        return nationalRegistriesConfig.getAde().getCheckCfTrustSecret();
    }

    public String getAuthChannelData() {
        return nationalRegistriesConfig.getAde().getAuth();
    }
}
