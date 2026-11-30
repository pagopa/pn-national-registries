package it.pagopa.pn.national.registries.config.anpr;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AnprSecretConfig {
    private final NationalRegistriesConfig nationalRegistriesConfig;

    public String getPdndSecretName() {
        return nationalRegistriesConfig.getAnpr().getPdndClientSecret();
    }

    public String getEnvironmentType() {
        return nationalRegistriesConfig.getEnvironmentType();
    }

    public String getTrustSecret() {
        return nationalRegistriesConfig.getAnpr().getTrustSecret();
    }
}
