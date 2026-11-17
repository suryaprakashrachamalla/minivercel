package com.minivercel.build;

/**
 * The build failed because of the repository itself: a failing build command, a missing output
 * directory, an invalid artifact. Retrying would fail the same way, so the worker does not.
 */
public class BuildFailedException extends Exception {

	public BuildFailedException(String message) {
		super(message);
	}

}
