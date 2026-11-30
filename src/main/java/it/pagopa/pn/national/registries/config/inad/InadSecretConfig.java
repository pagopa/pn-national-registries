package it.pagopa.pn.national.registries.config.inad;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class InadSecretConfig {

    private final NationalRegistriesConfig nationalRegistriesConfig;

    public String getPdndSecret() {
        return nationalRegistriesConfig.getInad().getPdndClientSecret();
    }
}
