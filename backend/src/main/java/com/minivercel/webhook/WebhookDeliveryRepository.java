package com.minivercel.webhook;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID> {

	boolean existsByDeliveryId(String deliveryId);

}
