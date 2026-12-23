package com.example.btp.scaffold.common.jpa;

import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Small fluent wrapper around Spring Data JPA Specifications.
 *
 * <pre>{@code
 * PageResponseDTO<InvoiceEntity> page = JpaQuery.of(repository)
 *         .page(request)
 *         .eq(InvoiceEntity::getStatus, "OPEN")
 *         .or(q -> q.like(InvoiceEntity::getInvoiceNo, "INV")
 *                   .eq(InvoiceEntity::getType, "DEBIT"))
 *         .orderByDesc(InvoiceEntity::getCreatedAt)
 *         .list();
 * }</pre>
 */
public class JpaQuery<T> {

    private static final Logger log = LoggerFactory.getLogger(JpaQuery.class);
    private static final int MAX_PAGE_SIZE = 500;

    private final JpaSpecificationExecutor<T> repository;
    private final List<Specification<T>> specifications = new ArrayList<>();
    private final List<OrderMeta> orderMetas = new ArrayList<>();
    private PageRequestDTO pageRequest;

    private JpaQuery(JpaSpecificationExecutor<T> repository) {
        this.repository = repository;
    }

    public static <T> JpaQuery<T> of(JpaSpecificationExecutor<T> repository) {
        return new JpaQuery<>(repository);
    }

    // ------------------------------------------------------------------ paging

    public JpaQuery<T> page(PageRequestDTO request) {
        this.pageRequest = request;
        if (request != null) {
            bindQueryFields(request);
        }
        return this;
    }

    public <P extends PageRequestDTO> JpaQuery<T> apply(
            P request, BiFunction<JpaQuery<T>, P, JpaQuery<T>> customizer) {
        if (request != null) {
            customizer.apply(this, request);
        }
        return this;
    }

    private void bindQueryFields(PageRequestDTO request) {
        for (Field field : allFields(request.getClass())) {
            QueryField annotation = field.getAnnotation(QueryField.class);
            if (annotation == null) {
                continue;
            }
            field.setAccessible(true);
            Object value;
            try {
                value = field.get(request);
            } catch (IllegalAccessException e) {
                continue;
            }
            if (isEmpty(value)) {
                continue;
            }
            String property = annotation.name().isEmpty() ? field.getName() : annotation.name();
            switch (annotation.op()) {
                case EQ -> eq(property, value);
                case LIKE -> like(property, value.toString());
                case IN -> {
                    if (value instanceof Collection<?> collection) {
                        in(property, collection);
                    }
                }
                case GE -> ge(property, comparable(value));
                case LE -> le(property, comparable(value));
            }
        }
    }

    private static boolean isEmpty(Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof String text) {
            return text.isBlank();
        }
        return value instanceof Collection<?> collection && collection.isEmpty();
    }

    @SuppressWarnings("unchecked")
    private static Comparable<Object> comparable(Object value) {
        return (Comparable<Object>) value;
    }

    // ------------------------------------------------------------------ filters

    public JpaQuery<T> where(Specification<T> specification) {
        if (specification != null) {
            specifications.add(specification);
        }
        return this;
    }

    public JpaQuery<T> eq(SFunction<T, ?> field, Object value) {
        if (value == null) {
            return this;
        }
        return eq(LambdaUtils.resolveFieldName(field), value);
    }

    private JpaQuery<T> eq(String property, Object value) {
        specifications.add((root, query, cb) ->
                cb.equal(resolvePath(root, property), value));
        return this;
    }

    public JpaQuery<T> like(SFunction<T, String> field, String value) {
        if (value == null || value.isBlank()) {
            return this;
        }
        return like(LambdaUtils.resolveFieldName(field), value);
    }

    private JpaQuery<T> like(String property, String value) {
        String escaped = escapeLike(value).toLowerCase(Locale.ROOT);
        specifications.add((root, query, cb) ->
                cb.like(cb.lower(resolveStringPath(root, property)), "%" + escaped + "%", '\\'));
        return this;
    }

    public JpaQuery<T> in(SFunction<T, ?> field, Collection<?> values) {
        if (values == null || values.isEmpty()) {
            return this;
        }
        return in(LambdaUtils.resolveFieldName(field), values);
    }

    private JpaQuery<T> in(String property, Collection<?> values) {
        specifications.add((root, query, cb) ->
                resolvePath(root, property).in(values));
        return this;
    }

    /** {@code field IN (values) OR field IS NULL} — useful for optional authorization dimensions. */
    public JpaQuery<T> inOrIsNull(SFunction<T, ?> field, Collection<?> values) {
        if (values == null || values.isEmpty()) {
            return this;
        }
        String property = LambdaUtils.resolveFieldName(field);
        specifications.add((root, query, cb) -> {
            Path<?> path = resolvePath(root, property);
            return cb.or(path.in(values), cb.isNull(path));
        });
        return this;
    }

    public JpaQuery<T> ge(SFunction<T, ? extends Comparable<?>> field, Comparable<?> value) {
        if (value == null) {
            return this;
        }
        return ge(LambdaUtils.resolveFieldName(field), value);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private JpaQuery<T> ge(String property, Comparable value) {
        specifications.add((root, query, cb) ->
                cb.greaterThanOrEqualTo((Expression) resolvePath(root, property), value));
        return this;
    }

    public JpaQuery<T> le(SFunction<T, ? extends Comparable<?>> field, Comparable<?> value) {
        if (value == null) {
            return this;
        }
        return le(LambdaUtils.resolveFieldName(field), value);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private JpaQuery<T> le(String property, Comparable value) {
        specifications.add((root, query, cb) ->
                cb.lessThanOrEqualTo((Expression) resolvePath(root, property), value));
        return this;
    }

    /** Groups the sub-query's predicates into one OR block. AND-ed with outer predicates. */
    public JpaQuery<T> or(Function<JpaQuery<T>, JpaQuery<T>> customizer) {
        JpaQuery<T> nested = new JpaQuery<>(repository);
        customizer.apply(nested);
        if (nested.specifications.isEmpty()) {
            return this;
        }
        specifications.add((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            for (Specification<T> spec : nested.specifications) {
                Predicate predicate = spec.toPredicate(root, query, cb);
                if (predicate != null) {
                    predicates.add(predicate);
                }
            }
            return predicates.isEmpty()
                    ? cb.disjunction()
                    : cb.or(predicates.toArray(Predicate[]::new));
        });
        return this;
    }

    // ------------------------------------------------------------------ sorting

    public JpaQuery<T> orderByAsc(SFunction<T, ?> field) {
        orderMetas.add(new OrderMeta(LambdaUtils.resolveFieldName(field), true));
        return this;
    }

    public JpaQuery<T> orderByDesc(SFunction<T, ?> field) {
        orderMetas.add(new OrderMeta(LambdaUtils.resolveFieldName(field), false));
        return this;
    }

    // ------------------------------------------------------------------ execution

    public PageResponseDTO<T> list() {
        PageRequestDTO request = pageRequest != null ? pageRequest : new PageRequestDTO();
        int current = normalizeCurrent(request.getCurrent());
        int size = normalizeSize(request.getSize());

        Page<T> page = repository.findAll(specification(request), PageRequest.of(current - 1, size));
        PageResponseDTO<T> response = new PageResponseDTO<>();
        response.setRecords(page.getContent());
        response.setTotal(page.getTotalElements());
        response.setPages(page.getTotalPages());
        response.setCurrent(current);
        response.setSize(size);
        return response;
    }

    /** Returns all matching rows without paging (exports/reports); honors filters and sorting. */
    public List<T> listAll() {
        return listAll(new PageRequestDTO());
    }

    public List<T> listAll(PageRequestDTO request) {
        return repository.findAll(specification(request));
    }

    /** Maps entities to DTOs by property name. Prefer explicit mapper methods for complex DTOs. */
    public <R> PageResponseDTO<R> list(Class<R> dtoType) {
        PageResponseDTO<T> source = list();
        List<R> records = source.getRecords().stream()
                .map(entity -> copy(entity, dtoType))
                .toList();
        PageResponseDTO<R> response = new PageResponseDTO<>();
        response.setRecords(records);
        response.setTotal(source.getTotal());
        response.setPages(source.getPages());
        response.setCurrent(source.getCurrent());
        response.setSize(source.getSize());
        return response;
    }

    private <R> R copy(T entity, Class<R> dtoType) {
        try {
            R dto = dtoType.getDeclaredConstructor().newInstance();
            BeanUtils.copyProperties(entity, dto);
            return dto;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot instantiate DTO " + dtoType.getName(), e);
        }
    }

    private Specification<T> specification(PageRequestDTO request) {
        List<OrderMeta> orders = new ArrayList<>(orderMetas);
        if (orders.isEmpty()) {
            parseSort(request.getAscs()).forEach(field -> orders.add(new OrderMeta(field, true)));
            parseSort(request.getDescs()).forEach(field -> orders.add(new OrderMeta(field, false)));
        }
        List<OrderMeta> finalOrders = List.copyOf(orders);
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            for (Specification<T> spec : specifications) {
                Predicate predicate = spec.toPredicate(root, query, cb);
                if (predicate != null) {
                    predicates.add(predicate);
                }
            }
            boolean countQuery = query != null
                    && (Long.class.equals(query.getResultType()) || long.class.equals(query.getResultType()));
            if (query != null && !countQuery && !finalOrders.isEmpty()) {
                List<Order> jpaOrders = new ArrayList<>();
                for (OrderMeta order : finalOrders) {
                    try {
                        Path<?> path = resolvePath(root, order.getField());
                        jpaOrders.add(order.isAsc() ? cb.asc(path) : cb.desc(path));
                    } catch (IllegalArgumentException e) {
                        log.warn("Ignoring unknown sort field '{}'", order.getField());
                    }
                }
                if (!jpaOrders.isEmpty()) {
                    query.orderBy(jpaOrders);
                }
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static List<String> parseSort(String sort) {
        if (sort == null || sort.isBlank()) {
            return Collections.emptyList();
        }
        return Arrays.stream(sort.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .filter(s -> s.matches("[a-zA-Z0-9_.]+"))
                .distinct()
                .toList();
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static int normalizeCurrent(Integer current) {
        return current == null || current <= 0 ? 1 : current;
    }

    private static int normalizeSize(Integer size) {
        if (size == null || size <= 0) {
            return 20;
        }
        return Math.min(size, MAX_PAGE_SIZE);
    }

    private static List<Field> allFields(Class<?> type) {
        List<Field> fields = new ArrayList<>();
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            fields.addAll(Arrays.asList(current.getDeclaredFields()));
        }
        return fields;
    }

    private static Path<?> resolvePath(Path<?> root, String property) {
        Path<?> path = root;
        for (String part : property.split("\\.")) {
            path = path.get(part);
        }
        return path;
    }

    @SuppressWarnings("unchecked")
    private static Expression<String> resolveStringPath(Path<?> root, String property) {
        return (Expression<String>) resolvePath(root, property);
    }
}
