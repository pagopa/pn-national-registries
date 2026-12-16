package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.StringUtils;

import java.util.Optional;

public abstract class UtilsAnprAddressStrategy {

    private static final int DEFAULT_MAX_LEN = -1; //disable maxLength check
    private Integer maxLen = DEFAULT_MAX_LEN;

    @Autowired
    public void setMaxLength(NationalRegistriesConfig config) {
        this.maxLen = Optional.ofNullable(config)
                .map(NationalRegistriesConfig::getAnpr)
                .map(NationalRegistriesConfig.Anpr::getAddressMaxLength).orElse(DEFAULT_MAX_LEN);
    }

    public void appendIfFits(StringBuilder sb, String value) {
        String token = Optional.ofNullable(value).map(String::strip).orElse("");
        if (token.isEmpty()) return;

        //Serve per calcolare lo spazio necessario ad aggiungere il token, considerando anche lo spazio se sb non è vuoto
        int extra = token.length() + (sb.isEmpty() ? 0 : 1);
        if (maxLen > 0 && sb.length() + extra > maxLen) return;

        if (!sb.isEmpty()) sb.append(' ');
        sb.append(token);
    }

    public String constructHouseNumber(String numeroCivico, String letteraNumeroCivico) {
        if (StringUtils.hasText(numeroCivico) && StringUtils.hasText(letteraNumeroCivico)) {
            return numeroCivico + "/" + letteraNumeroCivico;
        }else {
            return numeroCivico + letteraNumeroCivico;
        }
    }
}
