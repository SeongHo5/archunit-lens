
                package com.example.app.domain;

                import com.example.app.infra.Db;

                public class Order {
                    private Db db;

                    Db replace(Db next) {
                        return next;
                    }
                }
            
