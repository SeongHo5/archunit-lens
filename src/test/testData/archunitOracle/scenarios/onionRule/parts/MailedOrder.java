package com.example.shop.domain.model;

import com.example.shop.adapter.mail.Mailer;

public interface MailedOrder {
    Mailer mailer();
}
