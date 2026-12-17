package shop.domain;

import com.example.Registry;
import com.example.billing.Invoice;
import shop.web.Controller;
import shop.webapp.PageController;

public class Order {
    Invoice invoice;
    Registry registry;
    Controller controller;
    PageController pageController;
}
