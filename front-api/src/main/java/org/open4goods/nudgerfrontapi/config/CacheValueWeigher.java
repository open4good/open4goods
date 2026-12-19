package org.open4goods.nudgerfrontapi.config;

import com.github.benmanes.caffeine.cache.Weigher;
import org.openjdk.jol.info.ClassLayout;
import org.openjdk.jol.vm.VM;
import org.openjdk.jol.vm.VirtualMachine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/**
 * Weigher used by the Caffeine caches to estimate the retained byte cost of a
 * cached value: the sum of the sizes of the objects it reaches, read with JOL.
 *
 * <p>The weight is approximate: shared sub-graphs (e.g. interned strings,
 * singleton configuration referenced by a DTO) are counted on each cache entry
 * that reaches them, which slightly over-estimates retention. That is the safe
 * direction for an OOM defence.</p>
 *
 * <p>Two choices make the measure hold (GOU-4626, production OOM of 2026-12-19):</p>
 * <ul>
 *   <li>{@code jol.magicFieldOffset=true}: without it JOL gives no field offset for a record or a lambda, i.e. for
 *   every DTO. JOL reads the property once, when the first {@link VM#current()} initialises {@code HotspotUnsafe};
 *   loading its other classes does not read it. This class is the only JOL user of front-api, so its static block
 *   runs first. Checked on JDK 21 and 25, with and without {@code -Djdk.attach.allowAttachSelf=true}
 *   (production).</li>
 *   <li>the graph is walked here and not by {@code GraphLayout.parseInstance}, which follows {@link Class} objects
 *   (an {@link java.util.EnumMap} or {@link java.util.EnumSet} holds one) into the reflection caches of the JVM:
 *   on JDK 25 it meets a JDK record there, hence the failures of production. It also throws two exceptions per JDK
 *   field read: 1 s and 2 GB of garbage for a page of 100 products, against 40 ms and 16 MB here.</li>
 * </ul>
 *
 * <p>If a value still cannot be measured, the weigher returns {@link #UNMEASURABLE} and logs a warning once per
 * value class: {@link BoundedCaffeineCache} then refuses the value, so a cache never holds an unknown size.</p>
 */
public final class CacheValueWeigher implements Weigher<Object, Object> {

    private static final Logger LOGGER = LoggerFactory.getLogger(CacheValueWeigher.class);

    /** Weight of a value that could not be measured, never returned for a measured one. */
    static final int UNMEASURABLE = Integer.MAX_VALUE;

    /** Minimum weight, so a null/empty payload still costs one unit. */
    static final int MIN_WEIGHT_BYTES = 1;

    /** Value classes whose sizing failure was already logged as a warning. */
    private static final Set<Class<?>> WARNED_CLASSES = ConcurrentHashMap.newKeySet();

    /** Layout of each class met, computed once: reflection on every object would cost more than the walk. */
    private static final ClassValue<Layout> LAYOUTS = new ClassValue<>() {
        @Override
        protected Layout computeValue(final Class<?> type) {
            final VirtualMachine vm = VM.current();
            final LongStream referenceOffsets = Stream.<Class<?>>iterate(type, c -> c != null, Class::getSuperclass)
                    .flatMap(c -> Stream.of(c.getDeclaredFields()))
                    .filter(field -> !Modifier.isStatic(field.getModifiers()) && !field.getType().isPrimitive())
                    .mapToLong(vm::fieldOffset);
            return new Layout(ClassLayout.parseClass(type).instanceSize(), referenceOffsets.toArray());
        }
    };

    static {
        System.setProperty("jol.magicFieldOffset", "true");
    }

    @Override
    public int weigh(final Object key, final Object value) {
        if (value == null) {
            return MIN_WEIGHT_BYTES;
        }
        final Object payload = unwrap(value);
        if (payload == null) {
            return MIN_WEIGHT_BYTES;
        }
        try {
            return (int) Math.min(graphSize(payload), UNMEASURABLE - 1L);
        } catch (final Throwable t) {
            if (WARNED_CLASSES.add(payload.getClass())) {
                LOGGER.warn("Weigher could not size {} ({}); the value is not cached",
                        payload.getClass().getName(), t.getMessage());
            } else {
                LOGGER.debug("Weigher could not size {} ({}); the value is not cached",
                        payload.getClass().getName(), t.getMessage());
            }
            return UNMEASURABLE;
        }
    }

    /** Sums the size of every object reachable from {@code root}, each counted once, {@link Class} objects excluded. */
    private static long graphSize(final Object root) {
        final VirtualMachine vm = VM.current();
        final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        final Deque<Object> pending = new ArrayDeque<>();
        visit(root, visited, pending);
        long size = 0;
        while (!pending.isEmpty()) {
            final Object current = pending.pop();
            if (current.getClass().isArray()) {
                size += vm.sizeOf(current);
                if (current instanceof Object[] elements) {
                    for (final Object element : elements) {
                        visit(element, visited, pending);
                    }
                }
            } else {
                final Layout layout = LAYOUTS.get(current.getClass());
                size += layout.size();
                for (final long offset : layout.referenceOffsets()) {
                    visit(vm.getObject(current, offset), visited, pending);
                }
            }
        }
        return size;
    }

    private static void visit(final Object object, final Set<Object> visited, final Deque<Object> pending) {
        if (object != null && !(object instanceof Class) && visited.add(object)) {
            pending.push(object);
        }
    }

    private static Object unwrap(final Object value) {
        if (value instanceof ResponseEntity<?> entity) {
            return entity.getBody();
        }
        return value;
    }

    /** Size in bytes of the instances of a class, and offsets of their reference fields. */
    private record Layout(long size, long[] referenceOffsets) {
    }
}
