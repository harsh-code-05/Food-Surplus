package com.foodsurplus.order;

import java.util.List;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.foodsurplus.security.AuthenticatedUser;

/**
 * Customer reservation/order history endpoints and provider pickup code verification endpoint.
 */
@RestController
public class CustomerOrderController {

    private final CustomerOrderService orderService;

    public CustomerOrderController(CustomerOrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping("/customer/orders")
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerOrderResponse reserveOrder(
            JwtAuthenticationToken authentication,
            @Valid @RequestBody CreateCustomerOrderRequest request) {
        return orderService.reserveOrder(AuthenticatedUser.extractUserId(authentication), request);
    }

    @PostMapping("/customer/orders/{id}/cancel")
    public CustomerOrderResponse cancel(JwtAuthenticationToken auth, @PathVariable long id) {
        return orderService.cancel(AuthenticatedUser.extractUserId(auth), id);
    }

    @GetMapping("/customer/orders")
    public List<CustomerOrderResponse> listOwnOrders(JwtAuthenticationToken authentication) {
        return orderService.listOwnOrders(AuthenticatedUser.extractUserId(authentication));
    }

    @PostMapping("/provider/listings/{listingId}/orders/verify-pickup")
    public CustomerOrderResponse verifyPickup(
            @PathVariable Long listingId,
            JwtAuthenticationToken authentication,
            @Valid @RequestBody VerifyPickupRequest request) {
        return orderService.verifyPickup(listingId, AuthenticatedUser.extractUserId(authentication), request);
    }
}
