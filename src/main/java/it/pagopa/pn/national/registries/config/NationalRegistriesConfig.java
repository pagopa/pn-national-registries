package it.pagopa.pn.national.registries.config;

import it.pagopa.pn.commons.conf.SharedAutoConfiguration;
import lombok.Data;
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
    private boolean valCxIdEnabled;
    private boolean enableOldInipecFlow;

    private String pdndBaseURL;
    private String inadBaseURL;

    private Dao dao;
    private Integer queryLimit;
    private Inipec inipec;
    private Sqs sqs;
    private Inad inad;
    private Topic topic;


    private String addressCompositionMode;
    private Anpr anpr;

    private Integer ttl;

    @Data
    public static class Dao {
        private String shedlockTableName;
        private String batchesTableName;
        private String requestsTableName;
    }

    @Data
    public static class Sqs {
        private String outputQueueName;
        private String inputDlqQueueName;
        private String inputQueueName;
        private String pollingQueueName;
    }


    @Data
    public static class Inipec {
        private Integer maxBatchRequestSize;
        private Integer batchRequestMaxRetry;
        private String batchRequestPkSeparator;
        private Integer batchRequestRecoveryAfter;
        private Double pollingFirstAttemptDelaySecondsPerCf;
        private Integer pollingFirstAttemptFixedDelaySeconds;
        private Integer batchPollingInProgressMaxRetry;
        private Integer batchPollingMaxRetry;
        private Integer pollingErrorRetryAfter;
        private Integer pollingInProgressRetryAfter;
        private Integer requestRetryAfter;
    }

    @Data
    public static class Inad {
        private Integer maxBatchRequestSize;
        private Integer oldestRequestMaxWaitingSeconds;
        private Integer batchPollingInProgressMaxRetry;
        private Integer batchPollingMaxRetry;
        private Double pollingFirstAttemptDelaySecondsPerCf;
        private Integer pollingFirstAttemptFixedDelaySeconds;
        private Integer pollingErrorRetryAfter;
        private Integer pollingInProgressRetryAfter;
        private Integer batchRequestMaxRetry;
        private Integer requestRetryAfter;
    }

    @Data
    public static class Anpr {
        private Integer addressMaxLength;
    }

    @Data
    public static class Topic {
        private String outputQueueName;
        private String inputQueueName;
        private String inputDlqQueueName;
        private String gatewayResponseQueueName;
    }
}
