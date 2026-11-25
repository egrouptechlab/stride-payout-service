package com.stride.payout.messaging.config;

import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.stride.payout.exception.UnknownReferenceDataException;

import java.util.HashMap;
import java.util.Map;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.retry.RejectAndDontRequeueRecoverer;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConversionException;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.autoconfigure.amqp.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.RetryPolicy;
import org.springframework.retry.backoff.ExponentialBackOffPolicy;
import org.springframework.retry.interceptor.RetryOperationsInterceptor;
import org.springframework.retry.policy.SimpleRetryPolicy;

/**
 * Listener-container factory for Payout's {@code @RabbitListener} consumers: bounded,
 * exponential-backoff retry, then dead-letter once exhausted.
 */
@Configuration
public class RabbitListenerConfig {

    private static final int MAX_ATTEMPTS = 5;
    private static final long INITIAL_INTERVAL_MS = 1_000L;
    private static final double BACKOFF_MULTIPLIER = 2.0;
    private static final long MAX_INTERVAL_MS = 30_000L;

    /**
     * Conversion, argument and reference-data failures bypass retries and go to dead-letter.
     * Other failures use bounded retries.
     */
    private static final Map<Class<? extends Throwable>, Boolean> RETRYABLE_EXCEPTIONS = Map.of(
            MessageConversionException.class, false,
            InvalidFormatException.class, false,
            MismatchedInputException.class, false,
            IllegalArgumentException.class, false,
            UnknownReferenceDataException.class, false
    );

    @Bean
    public MessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public SimpleRabbitListenerContainerFactory payoutRabbitListenerContainerFactory(
            SimpleRabbitListenerContainerFactoryConfigurer configurer,
            ConnectionFactory connectionFactory,
            MessageConverter jsonMessageConverter) {

        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        configurer.configure(factory, connectionFactory);
        factory.setMessageConverter(jsonMessageConverter);
        // Reject exhausted/non-retryable deliveries so the queue's dead-letter binding routes them.
        factory.setDefaultRequeueRejected(false);
        factory.setAdviceChain(boundedRetryWithDeadLetterFallback());
        return factory;
    }

    private RetryOperationsInterceptor boundedRetryWithDeadLetterFallback() {
        RetryPolicy retryPolicy = new SimpleRetryPolicy(MAX_ATTEMPTS, new HashMap<>(RETRYABLE_EXCEPTIONS), true);

        ExponentialBackOffPolicy backOffPolicy = new ExponentialBackOffPolicy();
        backOffPolicy.setInitialInterval(INITIAL_INTERVAL_MS);
        backOffPolicy.setMultiplier(BACKOFF_MULTIPLIER);
        backOffPolicy.setMaxInterval(MAX_INTERVAL_MS);

        return RetryInterceptorBuilder.stateless()
                .retryPolicy(retryPolicy)
                .backOffPolicy(backOffPolicy)
                .recoverer(new RejectAndDontRequeueRecoverer())
                .build();
    }
}
