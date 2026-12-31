package com.keiichi.medguidelines.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableDoubleState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.keiichi.medguidelines.R
import com.keiichi.medguidelines.data.HistoricalEra
import com.keiichi.medguidelines.data.ImperialCourt
import com.keiichi.medguidelines.data.ONGOING_ERA_END
import com.keiichi.medguidelines.data.erasInWesternYear
import com.keiichi.medguidelines.data.fromSignedYear
import com.keiichi.medguidelines.data.modernEras
import com.keiichi.medguidelines.data.searchEras
import com.keiichi.medguidelines.data.toSignedYear
import com.keiichi.medguidelines.ui.component.Dimensions
import com.keiichi.medguidelines.ui.component.InputValue
import com.keiichi.medguidelines.ui.component.MedGuidelinesCard
import com.keiichi.medguidelines.ui.component.MedGuidelinesScaffold
import com.keiichi.medguidelines.ui.component.MyCustomSearchBar
import com.keiichi.medguidelines.ui.component.ScoreBottomAppBarVariable
import com.keiichi.medguidelines.ui.component.TextAndUrl
import com.keiichi.medguidelines.ui.component.TitleTopAppBarVariable

data class Calendar(
    var meiji: Int,
    var taisho: Int,
    var showa: Int,
    var heisei: Int,
    var reiwa: Int,
    var ac: Int
) {
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JgCalendarScreen(
    navController: NavController,
) {
    val configuration = LocalConfiguration.current
    val isJapaneseLocale = remember(configuration) {
        configuration.locales[0].language == "ja"
    }

    val references = listOf(
        TextAndUrl(R.string.jEraName, R.string.jgCalendarUrl),
        TextAndUrl(R.string.naojCalendarDatabase, R.string.naojCalendarDatabaseUrl),
    )
    val meiji = rememberSaveable { mutableDoubleStateOf(0.0) }
    val taisho = rememberSaveable { mutableDoubleStateOf(0.0) }
    val showa = rememberSaveable { mutableDoubleStateOf(0.0) }
    val heisei = rememberSaveable { mutableDoubleStateOf(0.0) }
    val reiwa = rememberSaveable { mutableDoubleStateOf(7.0) }
    val ac = rememberSaveable { mutableDoubleStateOf(2025.0) }

    var isMeijiDirectlySet by remember { mutableStateOf(false) }
    var isTaishoDirectlySet by remember { mutableStateOf(false) }
    var isShowaDirectlySet by remember { mutableStateOf(false) }
    var isHeiseiDirectlySet by remember { mutableStateOf(false) }
    var isReiwaDirectlySet by remember { mutableStateOf(false) }
    var isAcDirectlySet by remember { mutableStateOf(false) }

    var allCalendarScores by remember {
        mutableStateOf(
            Calendar(
                0,
                0,
                0,
                0,
                0,
                0
            )
        )
    }

    var eraQuery by rememberSaveable { mutableStateOf("") }
    val eraMatches = remember(eraQuery) { searchEras(eraQuery) }
    // 西暦は上の欄だけに表示し，年号のカードはその年と連動する（紀元前は負の数）
    val westernYear = fromSignedYear(ac.doubleValue.toInt())
    val acEraMatches = remember(westernYear) {
        if (westernYear != null && westernYear <= 1868) {
            erasInWesternYear(westernYear).filter { it.era !in modernEras }
        } else {
            emptyList()
        }
    }
    val cards = if (eraQuery.isBlank()) acEraMatches else eraMatches

    fun setWesternYear(year: Int) {
        val signedYear = toSignedYear(year).toDouble()
        if (ac.doubleValue == signedYear) return
        // 前の年が残っていると西暦がそちらに戻るので，先に消す（明治以降なら西暦から入り直す）
        listOf(meiji, taisho, showa, heisei, reiwa).forEach { it.doubleValue = 0.0 }
        ac.doubleValue = signedYear
    }

    fun search(query: String) {
        eraQuery = query
        searchEras(query).firstNotNullOfOrNull { it.westernYear }?.let(::setWesternYear)
    }

    val listState = rememberLazyListState()
    // 検索したら，西暦の欄が見えるように一番上に戻す
    LaunchedEffect(eraQuery.isBlank()) {
        if (eraQuery.isNotBlank()) listState.animateScrollToItem(0)
    }

    MedGuidelinesScaffold(
        topBar = {
            TitleTopAppBarVariable(
                title = buildAnnotatedString {
                    append(stringResource(R.string.JgCalendarTitle))
                },
                navController = navController,
                references = references,
            )
        },
        bottomBar = {
            // 明治より前の年なら，カードの年号も示す
            val oldEra = cards.map { it.era }
                .find { it !in modernEras && westernYear != null && it.eraYearIn(westernYear) != null }
            val displayText = if (oldEra != null && westernYear != null) {
                buildAnnotatedString {
                    append(eraNameText(oldEra))
                    append(" ")
                    append((oldEra.eraYearIn(westernYear) ?: 1).toGannenString(isJapaneseLocale))
                    append(stringResource(R.string.nen))
                    append("\n")
                    if (westernYear > 0) {
                        append(stringResource(R.string.ad))
                        append(" ")
                    }
                    append(westernYearText(westernYear))
                }
            } else
                buildAnnotatedString {

                    if (isMeijiDirectlySet) {
                        append(stringResource(R.string.meiji))
                        append(" ")
                        append(meiji.doubleValue.toInt().toGannenString(isJapaneseLocale))

                        append(stringResource(R.string.nen))
                        append("\n")
                    }
                    if(isTaishoDirectlySet) {
                        append(stringResource(R.string.taisho))
                        append(" ")
                        append(taisho.doubleValue.toInt().toGannenString(isJapaneseLocale))
                        append(stringResource(R.string.nen))
                        append("\n")
                    }
                    if (isShowaDirectlySet) {
                        append(stringResource(R.string.showa))
                        append(" ")
                        append(showa.doubleValue.toInt().toGannenString(isJapaneseLocale))
                        append(stringResource(R.string.nen))
                        append("\n")
                    }
                    if(isHeiseiDirectlySet) {
                        append(stringResource(R.string.heisei))
                        append(" ")
                        append(heisei.doubleValue.toInt().toGannenString(isJapaneseLocale))
                        append(stringResource(R.string.nen))
                        append("\n")
                    }
                    if(isReiwaDirectlySet) {
                        append(stringResource(R.string.reiwa))
                        append(" ")
                        append(reiwa.doubleValue.toInt().toGannenString(isJapaneseLocale))
                        append(stringResource(R.string.nen))
                        append("\n")
                    }
                    append(stringResource(R.string.ad))
                    append(" ")
                    append(ac.value.toInt().toString())
                    append(stringResource(R.string.nen))

                }
            ScoreBottomAppBarVariable(
                displayText = displayText
            )
        },
        modifier = Modifier,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxWidth(),
            contentPadding = PaddingValues(Dimensions.lazyColumnPadding),
            state = listState
        ) {
            item {
                allCalendarScores = inputAndCalculateCalendar(
                    meiji = meiji,
                    taisho = taisho,
                    showa = showa,
                    heisei = heisei,
                    reiwa = reiwa,
                    ac = ac,
                    isMeijiDirectlySet = isMeijiDirectlySet,
                    onIsMeijiDirectlySetChange = { isMeijiDirectlySet = it }, // Pass the setter
                    isTaishoDirectlySet = isTaishoDirectlySet,
                    onIsTaishoDirectlySetChange = { isTaishoDirectlySet = it }, // Pass the setter
                    isShowaDirectlySet = isShowaDirectlySet,
                    onIsShowaDirectlySetChange = { isShowaDirectlySet = it }, // Pass the setter
                    isHeiseiDirectlySet = isHeiseiDirectlySet,
                    onIsHeiseiDirectlySetChange = { isHeiseiDirectlySet = it }, // Pass the setter
                    isReiwaDirectlySet = isReiwaDirectlySet,
                    onIsReiwaDirectlySetChange = { isReiwaDirectlySet = it }, // Pass the setter
                    isAcDirectlySet = isAcDirectlySet,
                    onIsAcDirectlySetChange = { isAcDirectlySet = it }, // Pass the setter
                    // 上の欄に入力し始めたら，検索は終わりにする
                    onFocused = { eraQuery = "" }
                )
            }
            item {
                HistoricalEraSearchCard(
                    query = eraQuery,
                    onQueryChange = ::search,
                    isNotFound = eraMatches.isEmpty()
                )
            }
            items(cards, key = { it.era.name }) { match ->
                val era = match.era
                val linkedYear = westernYear?.let(era::eraYearIn)
                // 「じょうわ8」のように年の違うカードが並ぶときは，選んでいないカードにも検索した数字を出しておく
                val searchedYear = match.eraYear.takeIf { cards.any { it.westernYear == westernYear } }
                HistoricalEraInputCard(
                    era = era,
                    eraYear = linkedYear ?: searchedYear,
                    isLinked = linkedYear != null,
                    onEraYearChange = { setWesternYear(era.westernYearOf(it)) }
                )
            }
            item {
                Text(
                    text = stringResource(R.string.historicalEraNote),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            if (eraQuery.isBlank()) {
                items(eraMatches) { match ->
                    HistoricalEraRow(era = match.era, onClick = { search(match.era.name) })
                }
            }
        }
    }
}

@Composable
private fun HistoricalEraSearchCard(
    query: String,
    onQueryChange: (String) -> Unit,
    isNotFound: Boolean,
) {
    MedGuidelinesCard(modifier = Modifier.padding(Dimensions.cardPadding)) {
        Column(modifier = Modifier.padding(8.dp)) {
            Text(
                text = stringResource(R.string.historicalEras),
                style = MaterialTheme.typography.titleMedium
            )
            MyCustomSearchBar(
                searchQuery = query,
                onSearchQueryChange = onQueryChange,
                onSearch = {},
                placeholderText = R.string.historicalEraSearchLabel
            )
            if (isNotFound) {
                Text(
                    text = stringResource(R.string.historicalEraNotFound),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun eraNameText(era: HistoricalEra): String = when (era.court) {
    ImperialCourt.SOUTHERN -> "${era.name} (${stringResource(R.string.southernCourt)})"
    ImperialCourt.NORTHERN -> "${era.name} (${stringResource(R.string.northernCourt)})"
    null -> era.name
}

@Composable
private fun eraRangeText(era: HistoricalEra): String = when (era.endYear) {
    era.startYear -> westernYearText(era.startYear)
    ONGOING_ERA_END -> westernYearText(era.startYear) + "–"
    else -> westernYearText(era.startYear) + "–" + westernYearText(era.endYear)
}

@Composable
private fun HistoricalEraRow(era: HistoricalEra, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = eraNameText(era))
            Text(text = era.reading, style = MaterialTheme.typography.bodySmall)
        }
        Text(text = eraRangeText(era))
    }
}

/** 検索で見つかった年号の入力欄．西暦は画面上部の欄に表示する */
@Composable
private fun HistoricalEraInputCard(
    era: HistoricalEra,
    eraYear: Int?,
    isLinked: Boolean,
    onEraYearChange: (Int) -> Unit,
) {
    var isEditing by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    val isOutOfRange = isEditing && typed.isNotEmpty() && !era.hasYear(typed.toInt())

    MedGuidelinesCard(modifier = Modifier.padding(Dimensions.cardPadding)) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = eraNameText(era), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = era.reading,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = eraRangeText(era),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isOutOfRange) MaterialTheme.colorScheme.error else Color.Unspecified
                )
            }
            TextField(
                value = if (isEditing) typed else eraYear?.toString().orEmpty(),
                onValueChange = { text ->
                    typed = text.mapNotNull { it.digitToIntOrNull() }.take(3).joinToString("")
                    typed.toIntOrNull()?.takeIf(era::hasYear)?.let(onEraYearChange)
                },
                modifier = Modifier
                    .padding(5.dp)
                    .width(120.dp)
                    .onFocusChanged {
                        // 上の入力欄と同じく，選ぶと空になり，入力せずに離れると元の数字に戻る
                        if (it.isFocused && !isEditing) {
                            typed = ""
                            eraYear?.let(onEraYearChange)
                        }
                        isEditing = it.isFocused
                    },
                isError = isOutOfRange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Right),
                colors = TextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.onPrimary,
                    focusedContainerColor = MaterialTheme.colorScheme.onPrimary,
                    unfocusedTextColor = if (isLinked) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.surfaceDim,
                )
            )
            Text(text = stringResource(R.string.nen))
        }
    }
}

@Composable
private fun westernYearText(year: Int): String =
    if (year > 0) {
        stringResource(R.string.historicalEraYearsAd, year)
    } else {
        stringResource(R.string.historicalEraYearsBc, 1 - year)
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun inputAndCalculateCalendar(
    meiji: MutableDoubleState,
    taisho: MutableDoubleState,
    showa: MutableDoubleState,
    heisei: MutableDoubleState,
    reiwa: MutableDoubleState,
    ac: MutableDoubleState,
    isMeijiDirectlySet: Boolean,
    onIsMeijiDirectlySetChange: (Boolean) -> Unit, // Add this
    isTaishoDirectlySet: Boolean,
    onIsTaishoDirectlySetChange: (Boolean) -> Unit, // Add this
    isShowaDirectlySet: Boolean,
    onIsShowaDirectlySetChange: (Boolean) -> Unit, // Add this
    isHeiseiDirectlySet: Boolean,
    onIsHeiseiDirectlySetChange: (Boolean) -> Unit, // Add this
    isReiwaDirectlySet: Boolean,
    onIsReiwaDirectlySetChange: (Boolean) -> Unit, // Add this
    isAcDirectlySet: Boolean,
    onIsAcDirectlySetChange: (Boolean) -> Unit, // Change this
    onFocused: () -> Unit = {},
): Calendar {


    LaunchedEffect(meiji.doubleValue) {
        if (meiji.doubleValue > 0) { // Optional: only calculate if there's a value
            ac.doubleValue = meiji.doubleValue + 1867
            onIsMeijiDirectlySetChange(true) // Mark AC as being set by another component
            if (ac.doubleValue != 1912.0) {
                onIsTaishoDirectlySetChange(false)
            }
            onIsShowaDirectlySetChange(false)
            onIsHeiseiDirectlySetChange(false)
            onIsReiwaDirectlySetChange(false)
            onIsAcDirectlySetChange(true)
        }
    }

    // When Taisho changes, recalculate AC
    LaunchedEffect(taisho.doubleValue) {
        if (taisho.doubleValue > 0) {
            ac.doubleValue = taisho.doubleValue + 1911
            onIsTaishoDirectlySetChange(true)
            onIsMeijiDirectlySetChange(false)
            if (ac.doubleValue != 1926.0) {
                onIsShowaDirectlySetChange(false)
            }
            onIsHeiseiDirectlySetChange(false)
            onIsReiwaDirectlySetChange(false)
            onIsAcDirectlySetChange(true)
        }
    }
    LaunchedEffect(showa.doubleValue) {
        if (showa.doubleValue > 0) {
            ac.doubleValue = showa.doubleValue + 1925
            onIsShowaDirectlySetChange(true)
            onIsMeijiDirectlySetChange(false)
            onIsTaishoDirectlySetChange(false)
            if (ac.doubleValue != 1989.0) {
                onIsHeiseiDirectlySetChange(false)
            }
            onIsReiwaDirectlySetChange(false)
            onIsAcDirectlySetChange(true)
        }
    }
    LaunchedEffect(heisei.doubleValue) {
        if (heisei.doubleValue > 0) {
            ac.doubleValue = heisei.doubleValue + 1988
            onIsHeiseiDirectlySetChange(true)
            onIsMeijiDirectlySetChange(false)
            onIsTaishoDirectlySetChange(false)
            onIsShowaDirectlySetChange(false)
            if (ac.doubleValue != 2019.0) {
                onIsReiwaDirectlySetChange(false)
            }
            onIsAcDirectlySetChange(true)
        }
    }
    LaunchedEffect(reiwa.doubleValue) {
        if (reiwa.doubleValue > 0) {
            ac.doubleValue = reiwa.doubleValue + 2018
            onIsReiwaDirectlySetChange(true)
            onIsMeijiDirectlySetChange(false)
            onIsTaishoDirectlySetChange(false)
            onIsShowaDirectlySetChange(false)
            onIsHeiseiDirectlySetChange(false)
            onIsAcDirectlySetChange(true)
        }
    }

    LaunchedEffect(ac.doubleValue) {
        val acYear = ac.doubleValue.toInt()
        if (acYear != 0) {
            if (acYear < 1868) {
                onIsMeijiDirectlySetChange(false)
                onIsTaishoDirectlySetChange(false)
                onIsShowaDirectlySetChange(false)
                onIsHeiseiDirectlySetChange(false)
                onIsReiwaDirectlySetChange(false)
            }
            // Meiji (1868-1912)
            if (acYear in 1868..<1912) {
                meiji.doubleValue = (acYear - 1867).toDouble()
            } else {
                meiji.doubleValue = 0.0 // Clear if outside the range
            }
            if (acYear == 1912){
                meiji.doubleValue = 45.0
                taisho.doubleValue = 1.0
            }
            // Taisho (1912-1926)
            if (acYear in 1913..<1926) {
                taisho.doubleValue = (acYear - 1911).toDouble()
            } else if (acYear != 1912) {
                taisho.doubleValue = 0.0
            }
            if (acYear == 1926){
                taisho.doubleValue = 15.0
                showa.doubleValue = 1.0
            }

            // Showa (1926-1989)
            if (acYear in 1927..<1989) {
                showa.doubleValue = (acYear - 1925).toDouble()
            } else if (acYear != 1926) {
                showa.doubleValue = 0.0
            }
            if (acYear == 1989){
                showa.doubleValue = 64.0
                heisei.doubleValue = 1.0
            }

            // Heisei (1989-2019)
            if (acYear in 1990..<2019) {
                heisei.doubleValue = (acYear - 1988).toDouble()
            } else if (acYear != 1989) {
                heisei.doubleValue = 0.0
            }
            if(acYear == 2019) {
                heisei.doubleValue = 31.0
                reiwa.doubleValue = 1.0
            }

            // Reiwa (2019+)
            if (acYear > 2019) {
                reiwa.doubleValue = (acYear - 2018).toDouble()
            } else if(acYear != 2019) {
                reiwa.doubleValue = 0.0
            }

            // Now, set the input flags correctly
            onIsAcDirectlySetChange(true)
//            onIsMeijiDirectlySetChange(false)
//            onIsTaishoDirectlySetChange(false)
//            onIsShowaDirectlySetChange(false)
//            onIsHeiseiDirectlySetChange(false)
//            onIsReiwaDirectlySetChange(false)
        }
    }


    MedGuidelinesCard(
        modifier = Modifier
            .padding(
                Dimensions.cardPadding
            )
    ) {
        FlowRow(
            modifier = Modifier
                .padding(4.dp)
                .wrapContentHeight(
                    align = Alignment.Bottom
                ),
            itemVerticalAlignment = Alignment.Bottom,
        ) {
            InputValue(
                label = R.string.meiji, value = meiji,
                japaneseUnit = R.string.nen,
                isSetByOtherComponent = !isMeijiDirectlySet,
                onFocusChanged = { if (it) onFocused() }
            )
            InputValue(
                label = R.string.taisho, value = taisho,
                japaneseUnit = R.string.nen,
                isSetByOtherComponent = !isTaishoDirectlySet,
                onFocusChanged = { if (it) onFocused() }
            )
            InputValue(
                label = R.string.showa, value = showa,
                japaneseUnit = R.string.nen,
                isSetByOtherComponent = !isShowaDirectlySet,
                onFocusChanged = { if (it) onFocused() }
            )
            InputValue(
                label = R.string.heisei, value = heisei,
                japaneseUnit = R.string.nen,
                isSetByOtherComponent = !isHeiseiDirectlySet,
                onFocusChanged = { if (it) onFocused() }
            )
            InputValue(
                label = R.string.reiwa, value = reiwa,
                japaneseUnit = R.string.nen,
                isSetByOtherComponent = !isReiwaDirectlySet,
                onFocusChanged = { if (it) onFocused() }
            )
            InputValue(
                label = R.string.ad, value = ac,
                japaneseUnit = R.string.nen,
                isSetByOtherComponent = !isAcDirectlySet,
                onFocusChanged = { if (it) onFocused() }
            )
        }
    }

    val meiji = meiji.doubleValue.toInt()
    val taisho = taisho.doubleValue.toInt()
    val showa = showa.doubleValue.toInt()
    val heisei = heisei.doubleValue.toInt()
    val reiwa = reiwa.doubleValue.toInt()
    val ac = ac.doubleValue.toInt()

    val allScores =
        Calendar(
            meiji = meiji,
            taisho = taisho,
            showa = showa,
            heisei = heisei,
            reiwa = reiwa,
            ac = ac
        )
    return allScores
}

private fun Int.toGannenString(isJapaneseLocale: Boolean): String {
    return if (this == 1 && isJapaneseLocale) {
        "元" // You can also use a string resource here if you prefer
    } else {
        this.toString()
    }
}

@Preview
@Composable
fun JgCalendarScreenPreview() {
    JgCalendarScreen(navController = NavController(LocalContext.current))
}

