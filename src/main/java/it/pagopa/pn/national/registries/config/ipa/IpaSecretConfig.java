package it.pagopa.pn.national.registries.config.ipa;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class IpaSecretConfig {
    private final NationalRegistriesConfig nationalRegistriesConfig;

    public String getIpaSecret() {
        return nationalRegistriesConfig.getIpa().getSecret();
    }
}
