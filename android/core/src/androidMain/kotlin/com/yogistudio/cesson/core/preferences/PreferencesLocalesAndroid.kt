package com.yogistudio.cesson.core.preferences

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore

/** Le magasin de toujours (fichier « preferences ») : une seule instance par processus, comme l'exige DataStore. */
private val Context.preferencesCesson by preferencesDataStore(name = "preferences")

fun PreferencesLocales(context: Context): PreferencesLocales = PreferencesLocales(context.applicationContext.preferencesCesson)
