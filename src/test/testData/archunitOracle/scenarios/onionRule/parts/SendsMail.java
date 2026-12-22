package com.example.shop.application;

import com.example.shop.adapter.mail.Mailer;

public class SendsMail {
    void send() {
        new Mailer().send(null);
    }
}
