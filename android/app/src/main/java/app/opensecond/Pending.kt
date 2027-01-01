package app.opensecond

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.time.LocalDate

/**
 * Secondes en cours de préparation (découpe de la vidéo) après « Enregistrer ».
 * L'éditeur se ferme tout de suite : la découpe continue ici, en arrière-plan,
 * et l'agenda affiche un petit sablier sur le jour concerné jusqu'à la fin.
 */
object Pending {
    /** Vit aussi longtemps que l'appli (pas lié à un écran). Fil principal : Media3 y démarre ses montages. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val days = mutableStateListOf<LocalDate>()
    /** Augmente à chaque seconde terminée : l'agenda se recharge. */
    var done by mutableIntStateOf(0)
}
