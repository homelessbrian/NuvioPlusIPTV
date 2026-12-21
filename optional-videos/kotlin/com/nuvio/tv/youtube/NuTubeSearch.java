package com.nuvio.tv.youtube;

import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.youtubeapi.app.AppService;
import com.liskovsoft.youtubeapi.common.helpers.PostDataHelper;
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.SearchSectionMediaGroup;
import com.liskovsoft.youtubeapi.search.v2.SearchApi;
import com.liskovsoft.youtubeapi.search.v2.gen.SearchResult;
import com.liskovsoft.youtubeapi.search.v2.gen.SearchResultHelperKt;
import com.liskovsoft.youtubeapi.search.v2.gen.SearchSection;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Search filters the YouTube engine has no option for (its SearchOptions stop at videos, channels, playlists,
 * movies and live). Asks YouTube's search the same way the engine does, with YouTube's own filter code, and
 * returns the sections as the engine's search groups, so "load more" works on them like any other search.
 * Written in Java because the engine's search classes are Kotlin-internal to its own module.
 * Engine: MediaServiceCore as checked out by the build (Nuvio One at 54951ad); check this file if that moves.
 */
public final class NuTubeSearch {
    /** YouTube's search filter for Shorts (type = Shorts). */
    private static final String SHORTS = "EgIQCQ%3D%3D";

    private NuTubeSearch() {
    }

    /** Shorts for [query]. Blocking; call it off the main thread. Empty when YouTube sent nothing. */
    public static List<MediaGroup> shorts(String query) {
        return search(query, SHORTS);
    }

    private static List<MediaGroup> search(String query, String params) {
        List<MediaGroup> groups = new ArrayList<>();
        String data = "\"query\":" + JSONObject.quote(query) + ",\"params\":\"" + params + "\"";
        SearchApi api = RetrofitHelper.create(SearchApi.class);
        SearchResult result = RetrofitHelper.get(
                api.getSearchResult(PostDataHelper.createQueryTV(data), AppService.instance().getVisitorData()));
        if (result == null) return groups;
        List<SearchSection> sections = SearchResultHelperKt.getSections(result);
        if (sections == null) return groups;
        for (SearchSection section : sections) {
            if (section != null) groups.add(new SearchSectionMediaGroup(section));
        }
        return groups;
    }
}
