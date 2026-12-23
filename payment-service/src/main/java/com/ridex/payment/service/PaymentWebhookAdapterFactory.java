package com.ridex.payment.service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.ridex.payment.exception.PaymentProviderException;

@Component
public class PaymentWebhookAdapterFactory {

    private final Map<String, PaymentWebhookAdapter> adapters;

    public PaymentWebhookAdapterFactory(
            List<PaymentWebhookAdapter> adapters) {

        this.adapters = adapters.stream()
                .collect(Collectors.toUnmodifiableMap(
                        adapter -> adapter.provider()
                                .toLowerCase(Locale.ROOT),
                        Function.identity()));
    }

    public PaymentWebhookAdapter getAdapter(String provider) {

        PaymentWebhookAdapter adapter = adapters.get(
                provider.toLowerCase(Locale.ROOT));

        if (adapter == null) {
            throw new PaymentProviderException(
                    "Unsupported webhook provider: " + provider);
        }

        return adapter;
    }
}