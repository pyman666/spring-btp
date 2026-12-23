package com.example.btp.scaffold.common.jpa;

import java.lang.invoke.SerializedLambda;
import java.lang.reflect.Method;

/**
 * Resolves JavaBean getter references ({@code Entity::getName}) to entity property names.
 */
public final class LambdaUtils {

    private LambdaUtils() {
    }

    public static <T> String resolveFieldName(SFunction<T, ?> function) {
        try {
            Method writeReplace = function.getClass().getDeclaredMethod("writeReplace");
            writeReplace.setAccessible(true);
            SerializedLambda lambda = (SerializedLambda) writeReplace.invoke(function);

            String methodName = lambda.getImplMethodName();
            if (methodName.startsWith("get")) {
                methodName = methodName.substring(3);
            } else if (methodName.startsWith("is")) {
                methodName = methodName.substring(2);
            }
            if (methodName.isEmpty()) {
                throw new IllegalArgumentException("Lambda must reference a getter method");
            }
            return Character.toLowerCase(methodName.charAt(0)) + methodName.substring(1);
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException("Unable to resolve field name from lambda", e);
        }
    }
}
