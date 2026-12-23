package com.example.btp.scaffold.common.jpa;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * Common paging/sorting request. {@code ascs} / {@code descs} are comma-separated entity fields.
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PageRequestDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Integer current = 1;
    private Integer size = 20;
    private String ascs;
    private String descs;
}
