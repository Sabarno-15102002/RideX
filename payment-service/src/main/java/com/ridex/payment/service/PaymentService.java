package com.ridex.payment.service;

import java.util.UUID;

import com.ridex.payment.dto.PaymentMethod;
import com.ridex.payment.dto.response.FareQuoteResponse;
import com.ridex.payment.dto.response.PaymentInitiationResponse;
import com.ridex.payment.dto.response.PaymentRefundResponse;
import com.ridex.payment.dto.response.PaymentResponse;
import com.ridex.payment.event.TripCompletedEvent;

public interface PaymentService {

    PaymentResponse createPendingPayment(TripCompletedEvent event, FareQuoteResponse fareQuote);

    PaymentRefundResponse refund(UUID paymentId);

    PaymentResponse getPaymentForAuthenticatedRider(UUID tripId);

    PaymentResponse processPayment(UUID paymentId);

    PaymentInitiationResponse initiatePayment(UUID paymentId, PaymentMethod paymentMethod);

}
