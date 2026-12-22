
                package com.example.app.domain;

                import com.example.app.infra.Db;

                public class Invoice {
                    void print() {
                        //noinspection ArchUnitLens
                        System.out.println(Db.class);
                    }

                    void log() {
                        System.out.println(Db.class);
                    }
                }
            
