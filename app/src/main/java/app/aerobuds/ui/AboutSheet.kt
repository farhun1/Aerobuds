package app.aerobuds.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aerobuds.ui.components.Heading
import app.aerobuds.ui.components.LinkButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutSheet(onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Heading("About Aerobuds")
            Text("Controls your paired headphones over Bluetooth.")
            Heading("Privacy")
            Text("Everything stays on this device.")
            Text("The app has no internet permission.")
            Text("No account and no analytics.")
            Text("Only your phone equalizer settings and the “find my phone” switch are saved, inside the app. Names and headset data are not.")
            Heading("Fonts")
            Text("Doto and Space Grotesk, both under the SIL Open Font License 1.1.")
            Heading("Open source")
            Text("Aerobuds is free software under the GNU General Public License 3.0. The source code is at github.com/farhun1/aerobuds.")
            Text("AndroidHiddenApiBypass by LSPosed, under the Apache License 2.0. It opens the channel to AirPods.")
            Text("The code for most brands, such as Sony, Samsung, Bose, JBL, Pixel Buds, QCY and boAt, comes from the PairFree project, under the GNU General Public License 3.0.")
            Text("How AirPods talk was learned from the notes of the LibrePods and CAPod projects, soundcore headsets from OpenSCQ30, OnePlus earphones from oneplus-buds-omarchy and EncoDeck, HONOR earbuds from OpenFreebuds, oraimo FreePods from omarchy-oraimo-freepods, Nothing and CMF headsets from ear-web, ear-desktop, EarA, BudsLink and Gadgetbridge, and Edifier headsets from mEDIFIER, HyperEars, BudsLink and EncoDeck.")
            Text("Aerobuds is not made by or connected to Apple, Anker, Bose, Edifier, Google, HONOR, JBL, Nothing, OnePlus, oraimo, Samsung, Sony, Xiaomi or any other maker of headsets.")
            LinkButton("Close", onClose)
        }
    }
}
