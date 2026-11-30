package it.pagopa.pn.national.registries.config.adelegal;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AdeLegalSecretConfig {
    private final NationalRegistriesConfig nationalRegistriesConfig;

    public String getAuthChannelData() {
        return nationalRegistriesConfig.getAde().getAuth();
    }

    public String getTrustData() {
        return nationalRegistriesConfig.getAde().getLegalTrustSecret();
    }
}
