package it.pagopa.pn.national.registries.client;

import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.model.SSLData;
import it.pagopa.pn.national.registries.utils.X509CertificateUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.utils.StringUtils;

import javax.net.ssl.SSLException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Base64;

@Slf4j
@Component
@RequiredArgsConstructor
public class SecureWebClientUtils {

    private final NationalRegistriesConfig nationalRegistriesConfig;
    private final X509CertificateUtils x509CertificateUtils;

    public final SslContext getSslContext(SslContextBuilder sslContextBuilder, String trust) throws SSLException {
        boolean notHasTrust = StringUtils.isEmpty(trust);
        if (notHasTrust) {
            return sslContextBuilder.build();
        }
        return sslContextBuilder.trustManager(getTrustCertInputStream(trust)).build();
    }

    public final SslContext getSslContextForAde(SslContextBuilder sslContextBuilder, String trust ) throws SSLException {
        boolean notHasTrust = StringUtils.isEmpty(trust);
        if (notHasTrust) {
            return sslContextBuilder.build();
        }
        SSLData sslData = x509CertificateUtils.getKeyAndCertificate(nationalRegistriesConfig.getAde().getAuth());
        return sslContextBuilder.trustManager(getTrustCertInputStream(trust))
                .keyManager(x509CertificateUtils.getPrivateKey(sslData.getSecretid()), x509CertificateUtils.loadCertificate(sslData.getCert())).build();
    }



    protected final InputStream getTrustCertInputStream(String clientKeyPem) {
        return new ByteArrayInputStream(Base64.getDecoder().decode(clientKeyPem));
    }

}
