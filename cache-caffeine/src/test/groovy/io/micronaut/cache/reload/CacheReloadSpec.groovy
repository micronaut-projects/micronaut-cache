package io.micronaut.cache.reload

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.micronaut.cache.AbstractMapBasedSyncCache
import io.micronaut.cache.AsyncCache
import io.micronaut.cache.CacheManager
import io.micronaut.cache.CounterService
import io.micronaut.cache.SyncCache
import io.micronaut.cache.caffeine.DefaultSyncCache
import io.micronaut.cache.interceptor.CacheInterceptor
import io.micronaut.cache.interceptor.DefaultCacheKeyGenerator
import io.micronaut.context.ApplicationContext
import io.micronaut.context.RuntimeBeanDefinition
import io.micronaut.context.reload.ClassChange
import io.micronaut.context.reload.ClassChangeEvent
import io.micronaut.context.reload.ReloadStrategy
import io.micronaut.core.convert.ConversionService
import io.micronaut.core.type.Argument
import io.micronaut.inject.qualifiers.Qualifiers
import org.slf4j.LoggerFactory
import spock.lang.Specification

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.function.Supplier

class CacheReloadSpec extends Specification {

    private static final String RELOADER = 'io.micronaut.cache.DevelopmentCacheReloader'

    void "in development mode an in-place change of a cached class invalidates every cache, and a restart or an unrelated change does not"() {
        given:
        ApplicationContext context = devContext(true)
        CounterService service = context.getBean(CounterService)
        CacheInterceptor interceptor = context.getBean(CacheInterceptor)
        SyncCache<?> dynamic = context.getBean(CacheManager).getCache('dynamic')
        dynamic.put('key', 'value')

        expect: 'the reloader exists only in development mode'
        context.containsBean(reloader())

        when: 'a value is cached, then changes behind the cache'
        service.increment('one')
        service.incrementNoCache('one')

        then:
        service.getValue('one') == 1
        size(context, 'counter') == 1

        when: 'the application restarts: the new context has new caches'
        context.publishEvent(classChange([CounterService.classLoader] as Set, [], ReloadStrategy.RESTART))

        then:
        service.getValue('one') == 1
        dynamic.get('key', String).present
        context.getBean(CacheInterceptor).is(interceptor)

        when: 'a class without cache operations is redefined in place'
        context.publishEvent(classChange([] as Set, [new ClassChange(CacheReloadSpec.name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        then:
        service.getValue('one') == 1
        dynamic.get('key', String).present

        when: 'a class with cache operations is redefined in place'
        context.publishEvent(classChange([] as Set, [new ClassChange(CounterService.name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        then: 'every cache is emptied, the dynamic ones included'
        size(context, 'counter') == 0
        !dynamic.get('key', String).present

        and: 'the caches are recreated, and the interceptor and the advised beans with them, so that a call still pending writes into a cache nothing reads'
        !context.getBean(CacheManager).getCache('dynamic').is(dynamic)
        !context.getBean(CacheInterceptor).is(interceptor)
        !context.getBean(CounterService).is(service)

        and: 'the new bean caches through the new interceptor'
        context.getBean(CounterService).increment('two') == 1
        context.getBean(CounterService).incrementNoCache('two') == 2
        context.getBean(CounterService).getValue('two') == 1
        size(context, 'counter') == 1

        cleanup:
        context.close()
    }

    void "in development mode an in-place change of a key generator, or of the generated definition of a bean with cache operations, invalidates every cache"() {
        given:
        ApplicationContext context = devContext(true)
        String counterDefinition = context.getBeanDefinition(CounterService).getClass().name
        String managerDefinition = context.getBeanDefinition(CacheManager).getClass().name
        String keyGeneratorDefinition = context.getBeanDefinition(MappedKeyGenerator).getClass().name

        when: 'a class that is no longer loadable changes'
        cacheOne(context)
        context.publishEvent(classChange([] as Set, [new ClassChange('io.micronaut.cache.reload.Removed', ClassChange.Kind.REMOVED)], ReloadStrategy.RELOAD))

        then: 'nothing of the new generation was cached from it'
        size(context, 'counter') == 1

        when: 'the generated definition of a bean without cache operations changes'
        context.publishEvent(classChange([] as Set, [new ClassChange(managerDefinition, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        then:
        size(context, 'counter') == 1

        when: 'a cache key generator changes'
        context.publishEvent(classChange([] as Set, [new ClassChange(DefaultCacheKeyGenerator.name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        then: 'the keys of the cached values may no longer be the ones computed'
        size(context, 'counter') == 0

        when: 'the generated definition of a bean with cache operations changes'
        cacheOne(context)
        context.publishEvent(classChange([] as Set, [new ClassChange(counterDefinition, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        then:
        size(context, 'counter') == 0

        when: 'the generated definition of a key generator changes'
        cacheOne(context)
        context.publishEvent(classChange([] as Set, [new ClassChange(keyGeneratorDefinition, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        then:
        size(context, 'counter') == 0

        when: 'a change applied in place names no class, as a Python method body patched in place where the classes generated from it stayed the same does'
        cacheOne(context)
        context.publishEvent(classChange([] as Set, [], ReloadStrategy.RELOAD))

        then: 'what changed is unknown'
        size(context, 'counter') == 0

        cleanup:
        context.close()
    }

    void "in development mode an in-place change of a helper nested in a key generator, which changes the keys it computes, invalidates every cache"() {
        given:
        ApplicationContext context = devContext(true)
        MappedKeyGenerator generator = context.getBean(MappedKeyGenerator)
        String helper = generator.helper.getClass().name

        expect: 'the helper is a class of its own, nested in the key generator'
        helper.startsWith(MappedKeyGenerator.name + '$')

        and: 'a value is cached under the key the helper computes'
        context.getBean(MappedService).greet('fred') == 'Hello fred'

        when: 'the body of the helper is edited to map the names to lower case, and applied in place'
        MappedKeyGenerator.lowerCase = true
        context.publishEvent(classChange([] as Set, [new ClassChange(helper, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        then: 'a name the new mapping gives the key of the cached value is not served the value of another name'
        context.getBean(MappedService).greet('FRED') == 'Hello FRED'

        cleanup:
        MappedKeyGenerator.lowerCase = false
        context.close()
    }

    void "in development mode a reload waits for an asynchronous cache to be invalidated, and reports one that could not be"() {
        given:
        ApplicationContext context = devContext(true)
        ControlledAsyncCache async = new ControlledAsyncCache()
        context.registerSingleton(AsyncCache, async, Qualifiers.byName(async.name))
        Logger logger = (Logger) LoggerFactory.getLogger(RELOADER)
        ListAppender<ILoggingEvent> log = new ListAppender<>()
        log.start()
        logger.addAppender(log)
        ExecutorService executor = Executors.newSingleThreadExecutor()

        when: 'a class with cache operations is redefined in place'
        Future<?> reload = executor.submit { context.publishEvent(cachedClassChange()) }

        then: 'the reload waits for the asynchronous cache'
        async.invalidating.await(10, TimeUnit.SECONDS)
        pending(reload)

        when: 'the asynchronous cache is invalidated'
        async.invalidation.complete(true)
        reload.get(10, TimeUnit.SECONDS)

        then: 'the reload completes, and reports nothing'
        warnings(log).isEmpty()

        when: 'an asynchronous cache answers that it could not be invalidated'
        async.expectInvalidation()
        reload = executor.submit { context.publishEvent(cachedClassChange()) }

        then:
        async.invalidating.await(10, TimeUnit.SECONDS)
        pending(reload)

        when:
        async.invalidation.complete(false)
        reload.get(10, TimeUnit.SECONDS)

        then: 'the failure is reported with the name of the cache'
        warnings(log).size() == 1
        warnings(log)[0].contains(async.name)

        cleanup:
        logger.detachAppender(log)
        executor.shutdownNow()
        context.close()
    }

    void "in development mode a cached call still pending when a reload invalidates the caches does not write the result of the replaced code where the next call reads"() {
        given:
        ApplicationContext context = devContext(true)
        PendingService service = context.getBean(PendingService)
        CompletableFuture<String> replaced = new CompletableFuture<>()
        service.willReturn(replaced)

        when: 'a call misses the cache, and is still pending when a class with cache operations is redefined in place'
        CompletableFuture<String> call = service.lookup('fred')
        context.publishEvent(classChange([] as Set, [new ClassChange(PendingService.name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        and: 'it completes with what the replaced code computed'
        replaced.complete('old')

        then: 'its caller gets that result'
        call.get(10, TimeUnit.SECONDS) == 'old'

        when: 'the same key is looked up again'
        PendingService current = context.getBean(PendingService)
        current.willReturn(CompletableFuture.completedFuture('new'))

        then: 'the late write went to a cache nothing reads any more: the edited code computes the value, which is cached'
        current.lookup('fred').get(10, TimeUnit.SECONDS) == 'new'
        current.lookup('fred').get(10, TimeUnit.SECONDS) == 'new'

        cleanup:
        context.close()
    }

    void "in development mode a reload invalidates the caches of a manager whose names changed while they were copied"() {
        given:
        ApplicationContext context = devContext(true)
        ChangingCacheManager manager = new ChangingCacheManager()
        context.registerSingleton(CacheManager, manager, Qualifiers.byName('changing'))
        manager.cache.put('key', 'value')

        when: 'a class with cache operations is redefined in place, while a request adds a cache to the manager'
        context.publishEvent(cachedClassChange())

        then: 'the copy of the names is taken again, and the cache invalidated'
        manager.copies == 2
        manager.cache.nativeCache.isEmpty()

        cleanup:
        context.close()
    }

    void "in development mode an in-place change of a definition whose bean type no longer resolves invalidates every cache"() {
        given:
        ApplicationContext context = devContext(true)
        RuntimeBeanDefinition<Object> resolvable = RuntimeBeanDefinition.of(new Object())
        AtomicBoolean unresolvable = new AtomicBoolean()
        RuntimeBeanDefinition<Object> definition = (RuntimeBeanDefinition<Object>) Proxy.newProxyInstance(
            CacheReloadSpec.classLoader, [RuntimeBeanDefinition] as Class[], { proxy, Method method, Object[] args ->
                if (method.name == 'getBeanType' && unresolvable.get()) {
                    throw new NoClassDefFoundError('io/micronaut/cache/reload/Removed')
                }
                try {
                    Object result = method.invoke(resolvable, args)
                    // the reference loads the definition: this one, not the one it forwards to
                    return result.is(resolvable) ? proxy : result
                } catch (InvocationTargetException e) {
                    throw e.cause
                }
            } as InvocationHandler)
        context.registerBeanDefinition(definition)
        cacheOne(context)

        when: 'its class changes in place, and its bean type no longer loads'
        unresolvable.set(true)
        context.publishEvent(classChange([] as Set, [new ClassChange(definition.getClass().name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        then: 'what it was is unknown, so it counts'
        size(context, 'counter') == 0

        cleanup:
        unresolvable.set(false)
        context.close()
    }

    void "in development mode a reload that retires a classloader invalidates the caches and recreates the interceptor and the beans it advises"() {
        given:
        ApplicationContext context = devContext(true)
        CounterService service = context.getBean(CounterService)
        CacheInterceptor interceptor = context.getBean(CacheInterceptor)
        service.increment('one')

        expect:
        size(context, 'counter') == 1

        when:
        context.publishEvent(classChange([CounterService.classLoader] as Set, [], ReloadStrategy.RELOAD))
        CounterService recreated = context.getBean(CounterService)

        then: 'the cache is empty'
        size(context, 'counter') == 0

        and: 'the interceptor keyed by the retired methods is replaced, and the advised bean with it'
        !context.getBean(CacheInterceptor).is(interceptor)
        !recreated.is(service)

        and: 'the new bean caches through the new interceptor'
        recreated.increment('two') == 1
        recreated.incrementNoCache('two') == 2
        recreated.getValue('two') == 1
        size(context, 'counter') == 1

        cleanup:
        context.close()
    }

    void "in development mode a context that does not track bean dependencies invalidates the caches but keeps the interceptor"() {
        given:
        ApplicationContext context = devContext(false)
        CounterService service = context.getBean(CounterService)
        CacheInterceptor interceptor = context.getBean(CacheInterceptor)
        service.increment('one')

        expect:
        context.containsBean(reloader())

        when:
        context.publishEvent(classChange([CounterService.classLoader] as Set, [], ReloadStrategy.RELOAD))

        then:
        size(context, 'counter') == 0
        context.getBean(CacheInterceptor).is(interceptor)
        context.getBean(CounterService).is(service)

        cleanup:
        context.close()
    }

    void "outside development mode there is no reloader, and class changes leave the caches and the interceptor as they are"() {
        given:
        ApplicationContext context = ApplicationContext.run(cacheProperties())
        CounterService service = context.getBean(CounterService)
        CacheInterceptor interceptor = context.getBean(CacheInterceptor)
        CacheManager manager = context.getBean(CacheManager)
        service.increment('one')
        service.incrementNoCache('one')

        expect:
        !context.containsBean(reloader())

        when:
        context.publishEvent(classChange([CounterService.classLoader] as Set, [new ClassChange(CounterService.name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        then:
        size(context, 'counter') == 1
        service.getValue('one') == 1
        context.getBean(CacheInterceptor).is(interceptor)
        context.getBean(CacheManager).is(manager)
        context.getBean(CounterService).is(service)

        cleanup:
        context.close()
    }

    private static ApplicationContext devContext(boolean track) {
        return ApplicationContext.builder()
            .properties(cacheProperties() + ['micronaut.dev.enabled': true])
            .beanDependencyTrackingEnabled(track)
            .start()
    }

    private static Map<String, Object> cacheProperties() {
        return ['micronaut.caches.counter.maximum-size': 20, 'micronaut.caches.counter.test-mode': true]
    }

    private static long size(ApplicationContext context, String name) {
        DefaultSyncCache cache = (DefaultSyncCache) context.getBean(CacheManager).getCache(name)
        return cache.nativeCache.asMap().size()
    }

    /**
     * Caches a value through the bean the context holds now, which a reload may have recreated.
     */
    private static void cacheOne(ApplicationContext context) {
        context.getBean(CounterService).increment('one')
        assert size(context, 'counter') == 1
    }

    private static ClassChangeEvent cachedClassChange() {
        return classChange([] as Set, [new ClassChange(CounterService.name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD)
    }

    /**
     * Whether a reload is still running a while after it started waiting.
     */
    private static boolean pending(Future<?> reload) {
        try {
            reload.get(200, TimeUnit.MILLISECONDS)
            return false
        } catch (TimeoutException ignored) {
            return true
        }
    }

    private static List<String> warnings(ListAppender<ILoggingEvent> log) {
        return log.list.findAll { it.level == Level.WARN }*.formattedMessage
    }

    private static Class<?> reloader() {
        return Class.forName(RELOADER)
    }

    private static ClassChangeEvent classChange(Set<ClassLoader> retired, List<ClassChange> changes, ReloadStrategy strategy) {
        return new ClassChangeEvent(CacheReloadSpec, retired, CacheReloadSpec.classLoader, changes, strategy)
    }
}


/**
 * An asynchronous cache whose invalidation completes when, and how, the test says.
 */
class ControlledAsyncCache implements AsyncCache<Map<Object, Object>> {

    volatile CompletableFuture<Boolean> invalidation = new CompletableFuture<>()
    volatile CountDownLatch invalidating = new CountDownLatch(1)

    void expectInvalidation() {
        invalidation = new CompletableFuture<>()
        invalidating = new CountDownLatch(1)
    }

    @Override
    String getName() {
        return 'controlled'
    }

    @Override
    Map<Object, Object> getNativeCache() {
        return [:]
    }

    @Override
    <T> CompletableFuture<Optional<T>> get(Object key, Argument<T> requiredType) {
        return CompletableFuture.completedFuture(Optional.empty())
    }

    @Override
    <T> CompletableFuture<T> get(Object key, Argument<T> requiredType, Supplier<T> supplier) {
        return CompletableFuture.completedFuture(supplier.get())
    }

    @Override
    <T> CompletableFuture<Optional<T>> putIfAbsent(Object key, T value) {
        return CompletableFuture.completedFuture(Optional.empty())
    }

    @Override
    CompletableFuture<Boolean> put(Object key, Object value) {
        return CompletableFuture.completedFuture(true)
    }

    @Override
    CompletableFuture<Boolean> invalidate(Object key) {
        return CompletableFuture.completedFuture(true)
    }

    @Override
    CompletableFuture<Boolean> invalidateAll() {
        CompletableFuture<Boolean> result = invalidation
        invalidating.countDown()
        return result
    }
}

/**
 * A cache manager whose names change while the first copy of them is taken, as when a request creates a dynamic
 * cache meanwhile.
 */
class ChangingCacheManager implements CacheManager<Map<Object, Object>> {

    final MapCache cache = new MapCache('changing')
    int copies

    @Override
    Set<String> getCacheNames() {
        if (copies++ == 0) {
            // as the copy of a map a request adds a cache to meanwhile fails
            throw new ConcurrentModificationException()
        }
        return [cache.name] as Set
    }

    @Override
    SyncCache<Map<Object, Object>> getCache(String name) {
        return cache
    }
}

class MapCache extends AbstractMapBasedSyncCache<Map<Object, Object>> {

    private final String name

    MapCache(String name) {
        super(ConversionService.SHARED, new ConcurrentHashMap<Object, Object>())
        this.name = name
    }

    @Override
    String getName() {
        return name
    }
}
