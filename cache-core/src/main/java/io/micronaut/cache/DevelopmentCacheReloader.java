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
package io.micronaut.cache;

import io.micronaut.cache.annotation.CacheAnnotation;
import io.micronaut.cache.interceptor.CacheInterceptor;
import io.micronaut.cache.interceptor.CacheKeyGenerator;
import io.micronaut.context.BeanContext;
import io.micronaut.context.BeanRegistration;
import io.micronaut.context.WatchableBeanContext;
import io.micronaut.context.annotation.Context;
import io.micronaut.context.env.DevelopmentActive;
import io.micronaut.context.reload.ClassChange;
import io.micronaut.context.reload.ClassChangeEvent;
import io.micronaut.context.reload.ReloadStrategy;
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.Internal;
import io.micronaut.inject.BeanDefinition;
import io.micronaut.inject.ExecutableMethod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Keeps the caches and the cache interceptor in step with the code in development mode. It exists only in
 * development mode, so nothing of it is on the path of a cached invocation.
 *
 * <ul>
 *     <li>A class change applied in place that retires a classloader, or that redefines a class with cache
 *     operations or a cache key generator, or a class nested in one, invalidates every cache: the values were
 *     computed by the code it replaces, and can hold instances of the retired classes.</li>
 *     <li>A change applied in place that names no class, such as the body of a Python method patched where the
 *     classes generated from it stayed the same, invalidates every cache too: what changed is unknown.</li>
 *     <li>Whenever it invalidates the caches, it also recreates the cache beans and the cache managers, and with
 *     them, as the dependency graph records, the cache interceptors and the advised beans that hold one: a cached
 *     call that missed before the invalidation and completes after it, as a pending {@code CompletionStage} or
 *     {@code Publisher} does, writes what the replaced code computed through the interceptor it started on, into a
 *     cache that the new interceptor no longer reads. A cache whose entries live outside its bean, such as a remote
 *     store, which the new bean reads too, still receives such a late write. Nothing of this is on the path of a
 *     cached invocation.</li>
 *     <li>A class change applied in place that retires a classloader also recreates the cache interceptors,
 *     whose operation and key generator maps are keyed by the methods and classes of the retired generation,
 *     should one not be a dependent of a cache.</li>
 * </ul>
 *
 * <p>A change that restarts the application is ignored: the new context has new caches. Each bean is recreated
 * through {@link WatchableBeanContext#recreate(Object)}; a context that does not track bean dependencies recreates
 * nothing, and the beans are kept, rather than replaced under the beans that received them. The caches are still
 * invalidated. A recreation that would stop the running application, such as of a bean the server received, is
 * refused by the context, which has the development runtime restart the application instead.</p>
 *
 * <p>It holds the context only, never a cache bean: a bean that received one is a dependent of it, which
 * recreating it would destroy along with its watches.</p>
 *
 * @author graemerocher
 * @since 6.2.0
 */
@Internal
@Context
@DevelopmentActive
final class DevelopmentCacheReloader {

    private static final Logger LOG = LoggerFactory.getLogger(DevelopmentCacheReloader.class);

    /**
     * How long a reload waits for an asynchronous cache to be invalidated.
     */
    private static final Duration INVALIDATION_TIMEOUT = Duration.ofSeconds(30);

    /**
     * How many times the names of a manager's caches are copied before it is left out.
     */
    private static final int NAME_COPY_ATTEMPTS = 10;

    private final BeanContext beanContext;

    /**
     * @param beanContext The context, watched when it can be
     */
    DevelopmentCacheReloader(BeanContext beanContext) {
        this.beanContext = beanContext;
        if (beanContext instanceof WatchableBeanContext watchable) {
            watchable.classChanges().watch(this::onClassChange);
        }
    }

    private void onClassChange(ClassChangeEvent change) {
        if (change.strategy() == ReloadStrategy.RESTART) {
            return;
        }
        if (!change.retiredLoaders().isEmpty()) {
            invalidateAll("a reload retired a classloader");
            recreate("a reload retired a classloader", CacheInterceptor.class);
            return;
        }
        if (change.changes().isEmpty()) {
            // a change applied in place without a changed class, such as a Python method body patched in place
            invalidateAll("a reload changed code that no class names");
            return;
        }
        for (ClassChange classChange : change.changes()) {
            String className = classChange.className();
            if (isCachedOrNestedInCached(className, change.newLoader())) {
                invalidateAll(className + " changed");
                return;
            }
        }
        // what the beans were as the context was compiled: a change applied in place leaves the definitions as they
        // were, and the event tells those built from a changed class
        for (BeanDefinition<?> definition : beanContext.getAllBeanDefinitions()) {
            if (change.affectsDefinition(definition) && (generatesKeys(definition) || hasCacheOperations(definition))) {
                // named by the definition: its bean type may no longer resolve, which is why it counts
                invalidateAll("the bean of " + definition.getClass().getName() + " changed");
                return;
            }
        }
    }

    /**
     * Whether the class, or a class it is nested in, has cache operations or generates cache keys: the code of a
     * nested, inner, local or anonymous class runs as part of the classes enclosing it, such as a helper of a key
     * generator that maps the arguments to the key.
     *
     * @param className The binary name of the changed class
     * @param loader The loader of the new generation
     * @return Whether cached values may have been computed from what it replaces
     */
    private static boolean isCachedOrNestedInCached(String className, ClassLoader loader) {
        if (isCached(className, loader)) {
            return true;
        }
        int simpleName = className.lastIndexOf('.') + 1;
        for (int i = className.lastIndexOf('$'); i > simpleName; i = className.lastIndexOf('$', i - 1)) {
            if (isCached(className.substring(0, i), loader)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the new class has cache operations, on itself or its methods, or generates cache keys.
     *
     * @param className The changed class
     * @param loader The loader of the new generation
     * @return Whether cached values may have been computed from what it replaces
     */
    private static boolean isCached(String className, ClassLoader loader) {
        try {
            Class<?> type = Class.forName(className, false, loader);
            if (CacheKeyGenerator.class.isAssignableFrom(type) || anyCacheAnnotation(type.getAnnotations())) {
                return true;
            }
            for (Method method : type.getDeclaredMethods()) {
                if (anyCacheAnnotation(method.getAnnotations())) {
                    return true;
                }
            }
            return false;
        } catch (ClassNotFoundException | LinkageError e) {
            // removed, or not loadable on its own: nothing of the new generation was cached from it
            return false;
        }
    }

    private static boolean anyCacheAnnotation(Annotation[] annotations) {
        for (Annotation annotation : annotations) {
            if (annotation.annotationType().isAnnotationPresent(CacheAnnotation.class)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a bean generates cache keys: a class it is built from changed, such as a helper nested in it, so the
     * keys of the cached values may no longer be the ones it computes.
     *
     * @param definition The definition of the bean
     * @return Whether it is a cache key generator
     */
    private static boolean generatesKeys(BeanDefinition<?> definition) {
        try {
            return CacheKeyGenerator.class.isAssignableFrom(definition.getBeanType());
        } catch (RuntimeException | LinkageError e) {
            // a type that no longer resolves: what it was is unknown, so it counts
            return true;
        }
    }

    /**
     * Whether a bean has cache operations, on the class or an executable method.
     *
     * @param definition The definition of the bean
     * @return Whether the interceptor caches results of it
     */
    private static boolean hasCacheOperations(BeanDefinition<?> definition) {
        try {
            if (hasCacheAnnotation(definition.getAnnotationMetadata())) {
                return true;
            }
            for (ExecutableMethod<?, ?> method : definition.getExecutableMethods()) {
                if (hasCacheAnnotation(method.getAnnotationMetadata())) {
                    return true;
                }
            }
            return false;
        } catch (RuntimeException | LinkageError e) {
            // a method that no longer resolves: what it was is unknown, so it counts
            return true;
        }
    }

    private static boolean hasCacheAnnotation(AnnotationMetadata metadata) {
        return metadata.hasStereotype(CacheAnnotation.class);
    }

    /**
     * Invalidates every cache the context holds: the caches of each cache manager, which include the ones a
     * dynamic cache manager created on demand, and the cache beans. A manager or a cache nobody asked for yet
     * holds nothing. Then recreates the cache beans and the managers, so that a cached call still pending writes
     * its result into a cache nothing reads any more.
     *
     * @param reason Why, for the log
     */
    private void invalidateAll(String reason) {
        List<Object> caches = caches();
        if (!caches.isEmpty()) {
            LOG.debug("Invalidating {} caches: {}", caches.size(), reason);
            for (Object cache : caches) {
                if (!invalidate(cache)) {
                    return;
                }
            }
        }
        recreate(reason, SyncCache.class, AsyncCache.class, CacheManager.class);
    }

    /**
     * The caches the context holds, each once.
     *
     * @return The caches
     */
    private List<Object> caches() {
        List<Object> caches = new ArrayList<>();
        for (BeanRegistration<CacheManager> registration : beanContext.getActiveBeanRegistrations(CacheManager.class)) {
            CacheManager<?> manager = registration.bean();
            for (String name : cacheNames(manager)) {
                try {
                    add(caches, manager.getCache(name));
                } catch (RuntimeException e) {
                    LOG.debug("Cache {} not resolved for invalidation: {}", name, e.getMessage(), e);
                }
            }
        }
        for (BeanRegistration<SyncCache> registration : beanContext.getActiveBeanRegistrations(SyncCache.class)) {
            add(caches, registration.bean());
        }
        for (BeanRegistration<AsyncCache> registration : beanContext.getActiveBeanRegistrations(AsyncCache.class)) {
            add(caches, registration.bean());
        }
        return caches;
    }

    /**
     * The names of the caches of a manager, copied while a request may create a dynamic cache: the default manager
     * keeps them in a map that is not safe to read while another thread adds one, and a copy that ran into an
     * addition is taken again.
     *
     * @param manager The cache manager
     * @return The names, empty if no copy succeeded
     */
    private static List<String> cacheNames(CacheManager<?> manager) {
        RuntimeException failure = null;
        for (int attempt = 0; attempt < NAME_COPY_ATTEMPTS; attempt++) {
            try {
                return List.copyOf(manager.getCacheNames());
            } catch (RuntimeException e) {
                failure = e;
            }
        }
        LOG.warn("The caches of {} could not be listed for invalidation: {}", manager.getClass().getName(), failure.getMessage(), failure);
        return List.of();
    }

    /**
     * Invalidates a cache, and waits for an asynchronous one.
     *
     * @param cache The cache
     * @return Whether to go on: false once the thread is interrupted
     */
    private static boolean invalidate(Object cache) {
        try {
            if (cache instanceof SyncCache<?> sync) {
                sync.invalidateAll();
            } else if (cache instanceof AsyncCache<?> async) {
                // waited for: the reload completes only once nothing of the retired code can be served from the cache
                Boolean invalidated = async.invalidateAll().get(INVALIDATION_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
                if (Boolean.FALSE.equals(invalidated)) {
                    LOG.warn("Cache {} could not be invalidated: it reported a failure", async.getName());
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (RuntimeException | ExecutionException | TimeoutException e) {
            LOG.warn("Cache {} could not be invalidated: {}", ((Cache<?>) cache).getName(), e.getMessage(), e);
        }
        return true;
    }

    private static void add(List<Object> caches, Object cache) {
        for (Object taken : caches) {
            if (taken == cache) {
                return;
            }
        }
        caches.add(cache);
    }

    /**
     * Recreates the singletons of the types the context holds, and the beans that received them. Nothing is created
     * that was not created already.
     *
     * @param reason Why, for the log
     * @param types The bean types
     */
    private void recreate(String reason, Class<?>... types) {
        if (!(beanContext instanceof WatchableBeanContext context) || !context.isRecreateSupported()) {
            return;
        }
        // taken first: recreating one destroys the beans that received it, as the graph records them
        List<Object> beans = new ArrayList<>();
        for (Class<?> type : types) {
            for (BeanRegistration<?> registration : beanContext.getActiveBeanRegistrations(type)) {
                add(beans, registration.bean());
            }
        }
        if (beans.isEmpty()) {
            return;
        }
        LOG.debug("Recreating {} beans: {}", beans.size(), reason);
        for (Object bean : beans) {
            // false for a bean destroyed with one recreated before it, such as a cache manager with a cache it
            // received, and for a singleton registered at runtime, which is kept
            context.recreate(bean);
        }
    }
}
