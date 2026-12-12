package com.yogistudio.cesson.core.donnees

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

actual val DispatcherES: CoroutineDispatcher = Dispatchers.IO
