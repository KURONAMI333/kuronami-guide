// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/catnip/render/SuperByteBufferCache.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.catnip.render;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

public class SuperByteBufferCache {

	private static final SuperByteBufferCache INSTANCE = new SuperByteBufferCache();

	public static SuperByteBufferCache getInstance() {
		return INSTANCE;
	}

	protected final Map<Compartment<?>, Cache<Object, SuperByteBuffer>> caches = new HashMap<>();

	public synchronized void registerCompartment(Compartment<?> compartment) {
		caches.put(compartment, CacheBuilder.newBuilder()
			.<Object, SuperByteBuffer>removalListener(n -> n.getValue().delete())
			.build());
	}

	public synchronized void registerCompartment(Compartment<?> compartment, long ticksUntilExpired) {
		caches.put(compartment, CacheBuilder.newBuilder()
			.expireAfterAccess(ticksUntilExpired * 50, TimeUnit.MILLISECONDS)
			.<Object, SuperByteBuffer>removalListener(n -> n.getValue().delete())
			.build());
	}

	public <T> SuperByteBuffer get(Compartment<T> compartment, T key, Callable<SuperByteBuffer> callable) {
		Cache<Object, SuperByteBuffer> cache = caches.get(compartment);

		if (cache == null)
			throw new IllegalArgumentException("Trying to access Buffer Cache for not registered Compartment: " + compartment + " <" + key.getClass().getSimpleName() + ">");


		try {
			return cache.get(key, callable);
		} catch (ExecutionException e) {
			e.printStackTrace();
			throw new RuntimeException("Unable to populate Buffer Cache for key: " + key + " <" + key.getClass().getSimpleName() + ">");
		}
	}

	public <T> void invalidate(Compartment<T> compartment, T key) {
		caches.get(compartment).invalidate(key);
	}

	public void invalidate(Compartment<?> compartment) {
		caches.get(compartment).invalidateAll();
	}

	public void invalidate() {
		caches.forEach((compartment, cache) -> cache.invalidateAll());
	}

	public static class Compartment<T> {
	}

}
