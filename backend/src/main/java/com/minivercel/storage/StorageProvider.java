package com.minivercel.storage;

import java.io.IOException;
import java.io.InputStream;

/**
 * Where build artifacts live. Business logic only talks to this interface, so the local
 * filesystem implementation can be swapped for S3-compatible storage without touching it.
 *
 * An artifact is a set of files grouped under one server-generated key.
 */
public interface StorageProvider {

	/** Stores one file of an artifact and returns the number of bytes written. */
	long put(String artifactKey, String relativePath, InputStream content) throws IOException;

	boolean exists(String artifactKey);

	/** Removes an artifact and all of its files. Deleting a missing artifact is not an error. */
	void delete(String artifactKey);

}
