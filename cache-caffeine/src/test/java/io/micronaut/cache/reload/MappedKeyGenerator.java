/*
 * Copyright 2017-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.cache.reload;

import io.micronaut.cache.interceptor.CacheKeyGenerator;
import io.micronaut.core.annotation.AnnotationMetadata;
import jakarta.inject.Singleton;

import java.util.function.UnaryOperator;

/**
 * A key generator that maps the argument to the key with an anonymous helper, whose body a development reload can
 * redefine on its own: {@link #lowerCase} stands for such an edit.
 */
@Singleton
public class MappedKeyGenerator implements CacheKeyGenerator {

    /**
     * Whether the helper maps the name to lower case, as an edit of its body would have it do.
     */
    static volatile boolean lowerCase;

    final UnaryOperator<String> helper = new UnaryOperator<>() {
        @Override
        public String apply(String name) {
            return lowerCase ? name.toLowerCase() : name;
        }
    };

    @Override
    public Object generateKey(AnnotationMetadata annotationMetadata, Object... params) {
        return helper.apply((String) params[0]);
    }
}
