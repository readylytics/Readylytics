package app.readylytics.health.feature.settings.nav

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import app.readylytics.health.core.designsystem.cardContainer
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.feature.settings.R
import app.readylytics.health.feature.settings.search.ResolvedSearchItem
import app.readylytics.health.feature.settings.search.allSettingsSearchItems
import app.readylytics.health.feature.settings.search.matchSettingsItems

@Composable
fun SettingsHomeScreen(
    searchQuery: String,
    onSearchQueryChanged: (String) -> Unit,
    onCategorySelected: (SettingsCategoryId) -> Unit,
    onSearchResultSelected: (ResolvedSearchItem) -> Unit,
) {
    val resources = LocalContext.current.resources
    val resolvedItems =
        remember(resources) {
            allSettingsSearchItems.map {
                ResolvedSearchItem(
                    id = it.id,
                    categoryId = it.categoryId,
                    label = resources.getString(it.labelRes),
                    keywords = it.keywords,
                )
            }
        }
    val results =
        remember(resolvedItems, searchQuery) {
            matchSettingsItems(resolvedItems, searchQuery)
        }

    Column(modifier = Modifier.fillMaxSize()) {
        SettingsSearchBar(searchQuery = searchQuery, onSearchQueryChanged = onSearchQueryChanged)
        if (searchQuery.isBlank()) {
            CategoryList(onCategorySelected = onCategorySelected)
        } else {
            SearchResultsList(results = results, onSearchResultSelected = onSearchResultSelected)
        }
    }
}

@Composable
private fun SettingsSearchBar(
    searchQuery: String,
    onSearchQueryChanged: (String) -> Unit,
) {
    TextField(
        value = searchQuery,
        onValueChange = onSearchQueryChanged,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = MaterialTheme.spacing.pageHorizontal,
                    vertical = MaterialTheme.spacing.pageSectionGapSmall,
                ),
        placeholder = { Text(stringResource(R.string.settings_search_placeholder)) },
        leadingIcon = {
            Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.accessibility_search))
        },
        trailingIcon = {
            if (searchQuery.isNotEmpty()) {
                IconButton(onClick = { onSearchQueryChanged("") }, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.accessibility_clear))
                }
            }
        },
        shape = CircleShape,
        singleLine = true,
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
    )
}

@Composable
private fun CategoryList(onCategorySelected: (SettingsCategoryId) -> Unit) {
    val categories = SettingsCategoryId.entries
    SettingsList {
        itemsIndexed(items = categories, key = { _, category -> category.name }) { index, category ->
            SettingsRow(
                title = stringResource(category.titleRes),
                subtitle = stringResource(category.subtitleRes),
                shapes = ListItemDefaults.segmentedShapes(index = index, count = categories.size),
                onClick = { onCategorySelected(category) },
                icon = category.icon,
            )
        }
    }
}

@Composable
private fun SearchResultsList(
    results: List<ResolvedSearchItem>,
    onSearchResultSelected: (ResolvedSearchItem) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    if (results.isEmpty()) {
        Text(
            text = stringResource(R.string.settings_search_no_results),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(MaterialTheme.spacing.pageHorizontal),
        )
        return
    }
    SettingsList {
        itemsIndexed(items = results, key = { _, result -> result.id }) { index, result ->
            SettingsRow(
                title = result.label,
                subtitle = stringResource(result.categoryId.titleRes),
                shapes = ListItemDefaults.segmentedShapes(index = index, count = results.size),
                onClick = {
                    focusManager.clearFocus()
                    onSearchResultSelected(result)
                },
            )
        }
    }
}

@Composable
private fun SettingsList(content: LazyListScope.() -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = settingsListPadding(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        content = content,
    )
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String,
    shapes: ListItemShapes,
    onClick: () -> Unit,
    icon: ImageVector? = null,
) {
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        leadingContent = icon?.let { { Icon(imageVector = it, contentDescription = null) } },
        // One line each, so every row in the list has the same height.
        supportingContent = { Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.cardContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
