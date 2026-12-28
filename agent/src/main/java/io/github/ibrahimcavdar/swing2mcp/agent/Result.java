package io.github.ibrahimcavdar.swing2mcp.agent;

/** What an action did, for the reply. */
public final class Result {
    public final String message;
    /** False when the UI thread is still busy: no snapshot is taken then. */
    public final boolean settled;
    /** The action could not be done (e.g. the focus was refused); reported as an error. */
    public final boolean failed;

    public Result(String message, boolean settled) {
        this(message, settled, false);
    }

    public Result(String message, boolean settled, boolean failed) {
        this.message = message;
        this.settled = settled;
        this.failed = failed;
    }
}
