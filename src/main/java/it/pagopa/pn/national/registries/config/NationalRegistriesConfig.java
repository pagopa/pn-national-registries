package it.pagopa.pn.national.registries.config;

import it.pagopa.pn.commons.conf.SharedAutoConfiguration;
import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration
@ConfigurationProperties(prefix = "pn.national-registries")
@Data
@Import(SharedAutoConfiguration.class)
public class NationalRegistriesConfig {

    private boolean enablePfPecFallbackFlow;
    private boolean enableInadMassiveApi;
    private boolean enableOldInipecFlow;
    private boolean enableCxIdValidation;

    private String environmentType;
    private String issuer;
    private String healthCheckPath;
    private Integer customRetryMaxAttempts;
    private Integer batchRequestTtl;
    private Integer queryLimit;

    private Ade ade;
    private Anpr anpr;
    private Dao dao;
    private Inad inad;
    private Infocamere infocamere;
    private Inipec inipec;
    private Ipa ipa;
    private Pdnd pdnd;
    private Topic topic;

    @Data
    public static class Ade {
        @ToString.Exclude
        private String auth;
        private String legalBaseUrl;
        private String legalNameId;
        @ToString.Exclude
        private String legalTrustSecret;
        private String checkCfBaseUrl;
        @ToString.Exclude
        private String checkCfPdndClientSecret;
        @ToString.Exclude
        private String checkCfTrustSecret;
    }

    @Data
    public static class Anpr {
        private String baseUrl;
        @ToString.Exclude
        private String pdndClientSecret;
        @ToString.Exclude
        private String trustSecret;
        private String addressCompositionMode;
    }

    @Data
    public static class Dao {
        private String counterTableName;
        private String shedlockTableName;
        private String batchesTableName;
        private String requestsTableName;
    }

    @Data
    public static class Inipec {
        private Integer maxBatchSize;
        private String batchRequestPkSeparator;
        private Integer requestMaxRetry;
        private Integer requestRetryAfter;
        private Integer requestRecoveryAfter;
        private Integer pollingErrorMaxRetry;
        private Integer pollingInProgressMaxRetry;
        private Integer pollingErrorRetryAfter;
        private Integer pollingInProgressRetryAfter;
        private Double pollingFirstAttemptDelaySecondsPerCf;
        private Integer pollingFirstAttemptFixedDelaySeconds;
        private Integer pollingRecoveryAfter;

        private Integer maxBatchRequestSize;
        private Integer batchRequestMaxRetry;
        private Integer batchRequestRecoveryAfter;
    }

    @Data
    public static class Inad {
        private String baseUrl;
        @ToString.Exclude
        private String pdndClientSecret;
        private Integer maxBatchSize;
        private Integer requestMaxRetry;
        private Integer requestRetryAfter;
        private Integer requestOldestMaxWaitingSeconds;
        private Integer pollingErrorMaxRetry;
        private Integer pollingInProgressMaxRetry;
        private Double pollingFirstAttemptDelaySecondsPerCf;
        private Integer pollingFirstAttemptFixedDelaySeconds;
        private Integer pollingErrorRetryAfter;
        private Integer pollingInProgressRetryAfter;
        private Integer maxBatchRequestSize;
        private Integer oldestRequestMaxWaitingSeconds;
        private Integer batchPollingInProgressMaxRetry;
        private Integer batchPollingMaxRetry;
        private Integer batchRequestMaxRetry;
    }

    @Data
    public static class Infocamere {
        private String baseUrl;
        private String clientId;
        @ToString.Exclude
        private String certPath;
        private Integer connectionTimeoutMillis;
        private Integer readTimeoutMillis;
        private Integer maxRetryAttempts;
        private boolean retryOnTimeout;
        private Token token;
    }

    @Data
    public static class Ipa {
        private String baseUrl;
        @ToString.Exclude
        private String secret;
    }

    @Data
    public static class Pdnd {
        private String baseUrl;
        private String clientAssertionType;
        private String grantType;
        private Token token;
    }

    @Data
    public static class Token {
        private Integer deadline;
    }

    @Data
    public static class Topic {
        private String outputQueueName;
        private String inputQueueName;
        private String inputDlqQueueName;
        private String pollingQueueName;
        private String gatewayResponseQueueName;
    }
}
