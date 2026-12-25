package com.example.essence

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.URL
import java.net.URLEncoder

data class Station(
    val id: String,
    val adresse: String,
    val ville: String,
    val sp95: Double,
    val sp98: Double,
    val majSp95: String,
    val majSp98: String
)

fun chargerStations(where: String): List<Station> {
    val filtre = URLEncoder.encode(where, "UTF-8")
    val url = "https://data.economie.gouv.fr/api/explore/v2.1/catalog/datasets/" +
            "prix-des-carburants-en-france-flux-instantane-v2/exports/json?where=$filtre"
    val resultats = JSONArray(URL(url).readText())
    return List(resultats.length()) {
        val s = resultats.getJSONObject(it)
        Station(
            s.optString("id"),
            s.optString("adresse"),
            s.optString("ville"),
            s.optDouble("sp95_prix"),
            s.optDouble("sp98_prix"),
            s.optString("sp95_maj").take(10),
            s.optString("sp98_maj").take(10)
        )
    }
}

@SuppressLint("MissingPermission")
fun localiser(context: Context, resultat: (String?) -> Unit) {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val source = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        .firstOrNull { manager.isProviderEnabled(it) } ?: return resultat(null)
    LocationManagerCompat.getCurrentLocation(
        manager,
        source,
        null as android.os.CancellationSignal?,
        ContextCompat.getMainExecutor(context)
    ) { position ->
        resultat(position?.let {
            "within_distance(geom, geom'POINT(${it.longitude} ${it.latitude})', 10km)"
        })
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Ecran()
            }
        }
    }
}

@Composable
fun Ecran() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("essence", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var cp by remember { mutableStateOf(prefs.getString("cp", "") ?: "") }
    var sp98 by remember { mutableStateOf(prefs.getBoolean("sp98", false)) }
    var stations by remember { mutableStateOf(emptyList<Station>()) }
    var message by remember { mutableStateOf("") }
    var favoris by remember {
        mutableStateOf(prefs.getStringSet("favoris", emptySet())!!.toSet())
    }

    fun basculerFavori(id: String) {
        favoris = if (id in favoris) favoris - id else favoris + id
        prefs.edit().putStringSet("favoris", favoris).apply()
    }

    fun charger(where: String) {
        message = "Chargement..."
        stations = emptyList()
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { chargerStations(where) } }
                .onSuccess {
                    stations = it
                    message = if (it.isEmpty()) "Aucune station trouvée" else ""
                }
                .onFailure { message = "Erreur de connexion" }
        }
    }

    fun chercher() {
        if (cp.length != 5) return
        prefs.edit().putString("cp", cp).apply()
        charger("cp=\"$cp\"")
    }

    fun autourDeMoi() {
        message = "Localisation..."
        stations = emptyList()
        localiser(context) {
            if (it == null) message = "Position introuvable" else charger(it)
        }
    }

    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { reponses ->
        if (reponses.values.any { it }) autourDeMoi() else message = "Localisation refusée"
    }

    fun demanderPosition() = permission.launch(
        arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
    )

    LaunchedEffect(Unit) { demanderPosition() }

    val triees = stations
        .filter { !(if (sp98) it.sp98 else it.sp95).isNaN() }
        .sortedWith(
            compareBy<Station> { it.id !in favoris }
                .thenBy { if (sp98) it.sp98 else it.sp95 }
        )

    Scaffold { marges ->
        Column(
            Modifier.fillMaxSize().padding(marges).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to "SP95", true to "SP98").forEach { (valeur, nom) ->
                    FilterChip(
                        selected = sp98 == valeur,
                        onClick = {
                            sp98 = valeur
                            prefs.edit().putBoolean("sp98", valeur).apply()
                        },
                        label = { Text(nom) }
                    )
                }
            }
            Button(onClick = { demanderPosition() }, modifier = Modifier.fillMaxWidth()) {
                Text("Autour de moi")
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = cp,
                    onValueChange = { cp = it.filter(Char::isDigit).take(5) },
                    label = { Text("Code postal") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = { chercher() }) { Text("Chercher") }
            }
            if (message.isNotEmpty()) Text(message)
            else if (triees.isEmpty() && stations.isNotEmpty()) Text("Aucune station avec ce carburant")
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(triees, key = { it.id }) { station ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "%.3f €".format(if (sp98) station.sp98 else station.sp95),
                                    style = MaterialTheme.typography.headlineSmall
                                )
                                TextButton(onClick = { basculerFavori(station.id) }) {
                                    Text(
                                        if (station.id in favoris) "★" else "☆",
                                        style = MaterialTheme.typography.headlineSmall
                                    )
                                }
                            }
                            Text(station.adresse)
                            Text(station.ville)
                            Text(
                                "Mis à jour le " + if (sp98) station.majSp98 else station.majSp95,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}