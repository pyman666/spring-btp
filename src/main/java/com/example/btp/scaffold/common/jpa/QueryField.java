package com.example.btp.scaffold.common.jpa;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Maps a page-request field to an entity filter. {@link JpaQuery#page(PageRequestDTO)}
 * picks up annotated fields automatically.
 * <pre>
 * public class InvoicePageRequest extends PageRequestDTO {
 *     &#64;QueryField(op = QueryField.Op.LIKE)
 *     private String invoiceNumber;
 *
 *     &#64;QueryField(name = "supplierId", op = QueryField.Op.IN)
 *     private List&lt;String&gt; supplierIds;
 * }
 * </pre>
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface QueryField {

    /** Entity property name; defaults to the request field name. */
    String name() default "";

    Op op() default Op.EQ;

    enum Op {
        EQ,
        LIKE,
        IN,
        GE,
        LE
    }
}
