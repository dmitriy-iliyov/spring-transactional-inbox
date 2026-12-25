package io.github.inbox.orderdebezium.order;

public class OrderNotFoundException extends RuntimeException {

    public OrderNotFoundException(Long orderId) {
        super("Order %d not found".formatted(orderId));
    }
}
