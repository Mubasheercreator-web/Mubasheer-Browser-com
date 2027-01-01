package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.SearchEngine
import com.example.data.SearchSuggestionItem
import com.example.data.SuggestionSource
import com.example.ui.theme.PrivateContainer
import com.example.ui.theme.PrivatePurple

/**
 * Chrome / Opera-Mini-style expanding smart address bar overlay.
 *
 * Features:
 * - Auto-selects the full URL when opened for one-tap replacement.
 * - Keeps input and suggestions clearly above the soft keyboard via `imePadding()`.
 * - Highlights matching substrings inside live suggestions (Bookmarks, History, Frequent, URL, Online).
 * - Exposes quick privacy toggle for online search suggestions.
 */
@Composable
fun SmartAddressBarOverlay(
    initialQuery: String,
    searchEngine: SearchEngine,
    isIncognito: Boolean,
    onlineSuggestionsEnabled: Boolean,
    suggestions: List<SearchSuggestionItem>,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onSelectSuggestion: (SearchSuggestionItem) -> Unit,
    onToggleOnlineSuggestions: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    var fieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = initialQuery,
                selection = TextRange(0, initialQuery.length),
            ),
        )
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        onQueryChange(fieldValue.text)
    }

    val containerColor = if (isIncognito) PrivateContainer else MaterialTheme.colorScheme.background

    Surface(
        modifier = modifier
            .fillMaxSize()
            .background(containerColor)
            .statusBarsPadding()
            .imePadding()
            .testTag("smart_address_bar_overlay"),
        color = containerColor,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top expanded input bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("smart_omnibox_back"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                    )
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        1.5.dp,
                        if (isIncognito) PrivatePurple else MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isIncognito) Icons.Filled.VisibilityOff else Icons.Filled.Search,
                            contentDescription = null,
                            tint = if (isIncognito) PrivatePurple else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (fieldValue.text.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.search_hint_format, searchEngine.displayName),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = fieldValue,
                                onValueChange = { updated ->
                                    fieldValue = updated
                                    onQueryChange(updated.text)
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    imeAction = ImeAction.Search,
                                ),
                                keyboardActions = KeyboardActions(
                                    onSearch = { onSubmit(fieldValue.text) },
                                    onGo = { onSubmit(fieldValue.text) },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                                    .testTag("smart_omnibox_input"),
                            )
                        }
                        if (fieldValue.text.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    fieldValue = TextFieldValue("")
                                    onQueryChange("")
                                },
                                modifier = Modifier.testTag("smart_omnibox_clear"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.cd_clear_url),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Privacy control chip row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = onlineSuggestionsEnabled && !isIncognito,
                    onClick = { onToggleOnlineSuggestions(!onlineSuggestionsEnabled) },
                    enabled = !isIncognito,
                    label = {
                        Text(
                            when {
                                isIncognito -> "Local suggestions only (Private)"
                                onlineSuggestionsEnabled -> "Live suggestions ON"
                                else -> "Live suggestions OFF"
                            },
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    modifier = Modifier.testTag("smart_omnibox_privacy_chip"),
                )
                if (fieldValue.text.isNotBlank()) {
                    Text(
                        text = "Search ${searchEngine.displayName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable { onSubmit(fieldValue.text) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                items(suggestions, key = { "${it.source.name}:${it.text}:${it.targetUrl}" }) { item ->
                    val icon = when (item.source) {
                        SuggestionSource.URL -> Icons.Filled.Language
                        SuggestionSource.HISTORY -> Icons.Filled.History
                        SuggestionSource.BOOKMARK -> Icons.Filled.Bookmark
                        SuggestionSource.FREQUENT -> Icons.Filled.TrendingUp
                        SuggestionSource.ONLINE -> Icons.Filled.Search
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectSuggestion(item) }
                            .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp)
                            .testTag("smart_suggestion_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = when (item.source) {
                                SuggestionSource.BOOKMARK -> MaterialTheme.colorScheme.tertiary
                                SuggestionSource.URL -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = highlightMatch(item.text, fieldValue.text, MaterialTheme.colorScheme.primary),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (item.subtitle.isNotBlank()) {
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                val next = item.text
                                fieldValue = TextFieldValue(next, TextRange(next.length))
                                onQueryChange(next)
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Filled.NorthWest,
                                contentDescription = "Insert into address bar",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                        modifier = Modifier.padding(start = 50.dp),
                    )
                }

                if (suggestions.isEmpty() && fieldValue.text.isBlank()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Type a website address, keyword, or novel title to get started.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun highlightMatch(
    text: String,
    query: String,
    highlightColor: androidx.compose.ui.graphics.Color,
) = buildAnnotatedString {
    append(text)
    val q = query.trim()
    if (q.length < 2) return@buildAnnotatedString
    val idx = text.indexOf(q, ignoreCase = true)
    if (idx >= 0) {
        addStyle(
            style = SpanStyle(
                color = highlightColor,
                fontWeight = FontWeight.Bold,
            ),
            start = idx,
            end = (idx + q.length).coerceAtMost(text.length),
        )
    }
}
