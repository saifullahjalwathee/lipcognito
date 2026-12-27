package com.google.android.datatransport.runtime

import android.content.Context
import com.google.android.datatransport.Encoding
import com.google.android.datatransport.Transformer
import com.google.android.datatransport.Transport
import com.google.android.datatransport.TransportFactory

interface Destination

/** Hands out transports that go nowhere. */
class TransportRuntime private constructor() {
    @Suppress("UNUSED_PARAMETER")
    fun newFactory(destination: Destination): TransportFactory = Nowhere

    private object Nowhere : TransportFactory {
        override fun <T> getTransport(
            name: String,
            type: Class<T>,
            encoding: Encoding,
            transformer: Transformer<T, ByteArray>,
        ) = Transport<T> {}
    }

    companion object {
        private val only = TransportRuntime()

        @JvmStatic
        @Suppress("UNUSED_PARAMETER")
        fun initialize(context: Context) = Unit

        @JvmStatic
        fun getInstance() = only
    }
}
