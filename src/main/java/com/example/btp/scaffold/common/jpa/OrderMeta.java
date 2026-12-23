package com.example.btp.scaffold.common.jpa;

import lombok.Getter;

@Getter
public class OrderMeta {

    private final String field;
    private final boolean asc;

    public OrderMeta(String field, boolean asc) {
        this.field = field;
        this.asc = asc;
    }
}
