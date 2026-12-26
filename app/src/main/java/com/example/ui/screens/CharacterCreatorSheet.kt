package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.CatalogItem
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.ui.components.CatalogDropdown
import com.example.ui.components.ColorSwatchRow

private val clothColors = listOf(
    "#2E9B5F", "#2F7ED8", "#C0392B", "#E05263", "#8E44AD",
    "#FF8A2B", "#2C3E50", "#FFFFFF", "#F1C40F", "#16A085"
)

private val hairColors = listOf("#222222", "#4E342E", "#795548", "#CCCCCC", "#D35400", "#1A237E")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CharacterEditorDialog(
    initial: CharacterProfile,
    onDismiss: () -> Unit,
    onSave: (CharacterProfile) -> Unit,
    onSaveToLibrary: (CharacterProfile) -> Unit,
    onPickImage: (characterId: String, removeBg: Boolean) -> Unit
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    var removeBgOnPick by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("চরিত্র তৈরি ও এডিট") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { draft = draft.copy(name = it) },
                    label = { Text("নাম") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("char_name_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft.age.toString(),
                        onValueChange = { txt ->
                            val n = txt.filter(Char::isDigit).toIntOrNull()
                            if (n != null) draft = draft.copy(age = n.coerceIn(1, 120))
                        },
                        label = { Text("বয়স") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    CatalogDropdown(
                        label = "ধরন",
                        items = listOf(
                            CatalogItem("human", "মানুষ", "Human"),
                            CatalogItem("cartoon", "কার্টুন", "Cartoon"),
                            CatalogItem("animal", "প্রাণী", "Animal"),
                            CatalogItem("fantasy", "ফ্যান্টাসি", "Fantasy")
                        ),
                        selectedId = draft.species,
                        onSelect = { draft = draft.copy(species = it) },
                        modifier = Modifier.weight(1.4f)
                    )
                }

                CatalogDropdown(
                    label = "পোশাক",
                    items = Catalogs.outfits,
                    selectedId = draft.outfitType,
                    onSelect = { draft = draft.copy(outfitType = it) }
                )

                CatalogDropdown(
                    label = "চুলের স্টাইল",
                    items = Catalogs.hairStyles,
                    selectedId = draft.hairStyle,
                    onSelect = { draft = draft.copy(hairStyle = it) }
                )

                ColorSwatchRow(
                    label = "ত্বকের রং",
                    selectedHex = draft.skinColorHex,
                    swatches = Catalogs.skinSwatches,
                    onSelect = { draft = draft.copy(skinColorHex = it) }
                )

                ColorSwatchRow(
                    label = "জামার রং",
                    selectedHex = draft.shirtColorHex,
                    swatches = clothColors,
                    onSelect = { draft = draft.copy(shirtColorHex = it) }
                )

                ColorSwatchRow(
                    label = "প্যান্ট/নিচের রং",
                    selectedHex = draft.pantsColorHex,
                    swatches = clothColors,
                    onSelect = { draft = draft.copy(pantsColorHex = it) }
                )

                ColorSwatchRow(
                    label = "চুলের রং",
                    selectedHex = draft.hairColorHex,
                    swatches = hairColors,
                    onSelect = { draft = draft.copy(hairColorHex = it) }
                )

                Text("অতিরিক্ত অনুষঙ্গ", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("glasses" to "চশমা", "mustache" to "গোঁফ", "beard" to "দাড়ি").forEach { (id, lbl) ->
                        val active = id in draft.accessories
                        FilterChip(
                            selected = active,
                            onClick = {
                                draft = draft.copy(
                                    accessories = if (active) draft.accessories - id else draft.accessories + id
                                )
                            },
                            label = { Text(lbl) }
                        )
                    }
                }

                CatalogDropdown(
                    label = "হাতে বস্তু",
                    items = Catalogs.handItems,
                    selectedId = draft.handItem,
                    onSelect = { draft = draft.copy(handItem = it) }
                )

                Text("মুখের দিক", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("front" to "সামনে", "left" to "বামে", "right" to "ডানে").forEach { (id, lbl) ->
                        FilterChip(
                            selected = draft.faceDirection == id,
                            onClick = { draft = draft.copy(faceDirection = id) },
                            label = { Text(lbl) }
                        )
                    }
                }

                Text("উচ্চতা: ${"%.2f".format(draft.heightScale)}x", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = draft.heightScale,
                    onValueChange = { draft = draft.copy(heightScale = it) },
                    valueRange = 0.55f..1.35f
                )

                Text("শরীরের গড়ন: ${"%.2f".format(draft.bodyType)}x", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = draft.bodyType,
                    onValueChange = { draft = draft.copy(bodyType = it) },
                    valueRange = 0.7f..1.45f
                )

                CatalogDropdown(
                    label = "ভয়েসের ধরন",
                    items = Catalogs.voiceStyles,
                    selectedId = draft.voiceType,
                    onSelect = { draft = draft.copy(voiceType = it) }
                )

                Text("ভয়েস পিচ: ${"%.2f".format(draft.voicePitch)}", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = draft.voicePitch,
                    onValueChange = { draft = draft.copy(voicePitch = it) },
                    valueRange = 0.55f..1.8f
                )

                Text("কথার গতি: ${"%.2f".format(draft.voiceSpeed)}", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = draft.voiceSpeed,
                    onValueChange = { draft = draft.copy(voiceSpeed = it) },
                    valueRange = 0.6f..1.7f
                )

                OutlinedTextField(
                    value = draft.personality,
                    onValueChange = { draft = draft.copy(personality = it) },
                    label = { Text("ব্যক্তিত্ব / স্বভাব") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = draft.description,
                    onValueChange = { draft = draft.copy(description = it) },
                    label = { Text("সামঞ্জস্য বর্ণনা (Consistency Sheet)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                // Custom image + fixed flood-fill bg remover
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = removeBgOnPick, onCheckedChange = { removeBgOnPick = it })
                    Text("ছবি যুক্ত করলে একরঙা ব্যাকগ্রাউন্ড সরান", style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedButton(
                    onClick = {
                        onSave(draft)
                        onPickImage(draft.id, removeBgOnPick)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Image, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("কাস্টম PNG/ছবি যুক্ত করুন")
                }

                OutlinedButton(
                    onClick = { onSaveToLibrary(draft) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.BookmarkAdd, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("রিয়ুজেবল লাইব্রেরিতে রাখুন")
                }
                Spacer(Modifier.height(4.dp))
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(draft) },
                modifier = Modifier.testTag("char_save_button")
            ) {
                Text("সংরক্ষণ করুন")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("বাতিল") }
        }
    )
}
