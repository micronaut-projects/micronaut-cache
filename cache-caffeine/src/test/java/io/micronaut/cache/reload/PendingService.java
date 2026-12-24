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

import io.micronaut.cache.annotation.CacheConfig;
import io.micronaut.cache.annotation.Cacheable;
import jakarta.inject.Singleton;

import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * A service whose cached method returns the futures a test gives it, in order, so that a call can still be pending
 * when a development reload invalidates the caches.
 */
@Singleton
@CacheConfig("pending")
public class PendingService {

    private final Queue<CompletableFuture<String>> results = new ConcurrentLinkedQueue<>();

    /**
     * @param result What the next invocation of {@link #lookup(String)} returns
     */
    public void willReturn(CompletableFuture<String> result) {
        results.add(result);
    }

    @Cacheable
    public CompletableFuture<String> lookup(String name) {
        return results.remove();
    }
}
