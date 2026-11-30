package it.pagopa.pn.national.registries.client.infocamere;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.config.SsmParameterConsumerActivation;
import it.pagopa.pn.national.registries.model.SSLData;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.kms.model.SignRequest;
import software.amazon.awssdk.services.kms.model.SignResponse;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InfoCamereJwsGeneratorTest {

    @Mock
    private KmsClient kmsClient;

    @Mock
    private SsmParameterConsumerActivation ssmParameterConsumerActivation;

    @Test
    void testCreateAuthRest() {
        var config = new NationalRegistriesConfig();
        var infocamere = new NationalRegistriesConfig.Infocamere();
        infocamere.setBaseUrl("aud");
        infocamere.setClientId("clientID");
        infocamere.setCertPath("infoCamereAuthRestSecret");
        config.setInfocamere(infocamere);
        InfoCamereJwsGenerator authRest = new InfoCamereJwsGenerator(kmsClient, ssmParameterConsumerActivation, config);
        String scope = "test_scope";
        SSLData sslData = new SSLData();
        sslData.setCert("TestCert");
        sslData.setKeyId("KeyID");
        when(ssmParameterConsumerActivation.getParameterValue(infocamere.getCertPath(), SSLData.class)).thenReturn(Optional.of(sslData));
        SignResponse signResponse = SignResponse.builder()
                .signature(SdkBytes.fromByteArray("".getBytes(StandardCharsets.UTF_8)))
                .build();
        when(kmsClient.sign(any(SignRequest.class))).thenReturn(signResponse);
        Assertions.assertDoesNotThrow(() -> authRest.createAuthRest(scope));
        verify(ssmParameterConsumerActivation).getParameterValue(infocamere.getCertPath(), SSLData.class);
    }
}
