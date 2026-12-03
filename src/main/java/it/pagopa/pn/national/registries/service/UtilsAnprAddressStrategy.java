package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.StringUtils;

import java.util.Optional;

public abstract class UtilsAnprAddressStrategy {

    private static final int DEFAULT_MAX_LEN = 44;
    private Integer maxLen = DEFAULT_MAX_LEN;

    @Autowired
    private void initConfig(NationalRegistriesConfig config) {
        Integer addressMaxLength = config != null && config.getAnpr() != null
                ? config.getAnpr().getAddressMaxLength()
                : null;
        this.maxLen = addressMaxLength != null ? addressMaxLength : DEFAULT_MAX_LEN;
    }

    public void appendIfFits(StringBuilder sb, String value) {
        String token = Optional.ofNullable(value).map(String::strip).orElse("");
        if (token.isEmpty()) return;

        //Serve per calcolare lo spazio necessario ad aggiungere il token, considerando anche lo spazio se sb non è vuoto
        int extra = token.length() + (sb.isEmpty() ? 0 : 1);
        if (sb.length() + extra > maxLen) return;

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
