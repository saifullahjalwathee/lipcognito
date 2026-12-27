/*
 * MediaPipe reports usage figures to Google through a library called datatransport. This app leaves
 * that library out. MediaPipe still asks for it by name when it loads a model, so these classes stand
 * in for it. They accept a report and throw it away.
 */
package com.google.android.datatransport

@Suppress("unused") // The type is part of the original's shape.
class Encoding private constructor() {
    companion object {
        private val any = Encoding()

        @JvmStatic
        @Suppress("UNUSED_PARAMETER")
        fun of(name: String) = any
    }
}

class Event<T> private constructor() {
    companion object {
        @JvmStatic
        @Suppress("UNUSED_PARAMETER")
        fun <T> ofData(payload: T) = Event<T>()
    }
}

fun interface Transformer<T, U> {
    fun apply(input: T): U
}

fun interface Transport<T> {
    fun send(event: Event<T>)
}

interface TransportFactory {
    fun <T> getTransport(name: String, type: Class<T>, encoding: Encoding, transformer: Transformer<T, ByteArray>): Transport<T>
}
