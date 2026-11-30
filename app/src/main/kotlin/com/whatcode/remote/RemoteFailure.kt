package com.whatcode.remote

/** What went wrong with a remote job, as one of a few kinds the screens know how to explain. */
enum class FailureKind {
    HOST_NOT_FOUND,
    REFUSED,
    TIMEOUT,
    NETWORK,
    DROPPED,
    WRONG_LOGIN,
    KEY_PROBLEM,
    HOST_KEY_CHANGED,
    HOST_KEY_REFUSED,
    CERT_CHANGED,
    CERT_REFUSED,
    CERT_NOT_TRUSTED,
    MISSING,
    DENIED,
    EXISTS,
    NOT_EMPTY,
    NOT_A_FOLDER,
    CHANGED,
    TOO_BIG,
    CANCELLED,
    NEEDS_PASSWORD,
    FAILED,
}

/** A failed remote job: its [kind] and the words for the person. */
class RemoteFailure(val kind: FailureKind, val message: String) {
    /** True when asking again on a new connection may work. */
    val canRetry: Boolean get() = kind == FailureKind.DROPPED
    override fun toString(): String = "$kind: $message"
}

/** Thrown inside the clients; carries a [RemoteFailure] up to the code that reports it. */
open class RemoteException(val failure: RemoteFailure, cause: Throwable? = null) : Exception(failure.message, cause) {
    constructor(kind: FailureKind, message: String, cause: Throwable? = null) : this(RemoteFailure(kind, message), cause)
}
