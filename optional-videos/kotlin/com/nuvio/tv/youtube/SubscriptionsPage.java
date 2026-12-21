package com.nuvio.tv.youtube;

import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.youtubeapi.browse.v2.BrowseApi;
import com.liskovsoft.youtubeapi.browse.v2.BrowseApiHelper;
import com.liskovsoft.youtubeapi.browse.v2.gen.BrowseHelperKt;
import com.liskovsoft.youtubeapi.browse.v2.gen.BrowseResultTV;
import com.liskovsoft.youtubeapi.browse.v2.gen.Shelf;
import com.liskovsoft.youtubeapi.browse.v2.gen.ShelfListWrapper;
import com.liskovsoft.youtubeapi.browse.v2.gen.TabRenderer;
import com.liskovsoft.youtubeapi.common.models.gen.CommonHelperKt;
import com.liskovsoft.youtubeapi.common.models.gen.ItemWrapper;
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.MediaGroupOptions;
import com.liskovsoft.youtubeapi.common.models.impl.mediaitem.TabMediaItem;
import com.liskovsoft.youtubeapi.common.models.impl.mediaitem.WrapperMediaItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The parts of YouTube's TV Subscriptions page that the YouTube engine leaves out: the "Most relevant" row, the
 * Shorts row from your channels, and the channel list split the way YouTube shows it (its own top channels, then
 * every channel A–Z).
 *
 * The engine reads the same page for its Subscriptions feed but keeps only the rows of three that make up the
 * newest-first list (see its List&lt;Shelf&gt;.getItems() filter), so this asks for the page the same way and keeps
 * the rest. Written in Java because the engine's page classes are Kotlin-internal to its own module.
 * Engine: MediaServiceCore as checked out by the build (Nuvio One at 54951ad); its page classes may change if that
 * revision is moved, so check this file when updating it.
 */
public final class SubscriptionsPage {
    /** One subscribed channel: the item that opens its uploads, and its channel id (for Subscribe). */
    public static final class Channel {
        public final MediaItem item;
        public final String channelId;

        Channel(MediaItem item, String channelId) {
            this.item = item;
            this.channelId = channelId;
        }
    }

    /** The newest uploads come in rows of exactly this many; any other row is one of YouTube's extra rows. */
    private static final int ROW_SIZE = 3;
    private static final String SUBSCRIPTIONS_ID = "FEsubscriptions";

    public final List<MediaItem> relevant;
    public final String relevantTitle;
    public final List<MediaItem> shorts;
    /** The channels YouTube lists first (the ones you watch most), in YouTube's order. Can be empty. */
    public final List<Channel> topChannels;
    /** Every channel you follow, A–Z. */
    public final List<Channel> allChannels;

    private SubscriptionsPage(List<MediaItem> relevant, String relevantTitle, List<MediaItem> shorts,
                              List<Channel> topChannels, List<Channel> allChannels) {
        this.relevant = relevant;
        this.relevantTitle = relevantTitle;
        this.shorts = shorts;
        this.topChannels = topChannels;
        this.allChannels = allChannels;
    }

    /** Asks YouTube for the page. Blocking; call it off the main thread. Null when nothing usable came back. */
    public static SubscriptionsPage load() {
        MediaGroupOptions options = MediaGroupOptions.Companion.create(MediaGroup.TYPE_SUBSCRIPTIONS, null);
        BrowseApi api = RetrofitHelper.create(BrowseApi.class);
        BrowseResultTV result = RetrofitHelper.get(
                api.getBrowseResultTV(BrowseApiHelper.INSTANCE.getSubscriptionsQuery(options.getClientTV())));
        if (result == null) return null;
        List<TabRenderer> tabs = BrowseHelperKt.getTabs(result);
        if (tabs == null || tabs.isEmpty()) return null;

        // The rows: the "All" tab holds YouTube's extra rows plus the newest-first rows of three.
        TabRenderer all = null;
        for (TabRenderer tab : tabs) {
            if (SUBSCRIPTIONS_ID.equals(BrowseHelperKt.getBrowseId(tab))) { all = tab; break; }
        }
        if (all == null) all = tabs.get(0);
        List<MediaItem> relevant = new ArrayList<>();
        String relevantTitle = null;
        List<MediaItem> shorts = new ArrayList<>();
        ShelfListWrapper list = BrowseHelperKt.getTVListRenderer(all);
        List<Shelf> shelves = list != null ? list.getContents() : null;
        if (shelves != null) {
            boolean hasRowsOfThree = false;
            for (Shelf shelf : shelves) {
                List<ItemWrapper> items = shelf != null ? BrowseHelperKt.getItems(shelf) : null;
                if (items != null && items.size() == ROW_SIZE) { hasRowsOfThree = true; break; }
            }
            for (Shelf shelf : shelves) {
                if (shelf == null) continue;
                List<ItemWrapper> items = BrowseHelperKt.getItems(shelf);
                if (items == null || items.isEmpty()) continue;
                if (BrowseHelperKt.containsShorts(shelf)) {
                    if (shorts.isEmpty()) shorts.addAll(toMediaItems(items));
                } else if (hasRowsOfThree && items.size() != ROW_SIZE && relevant.isEmpty()) {
                    relevant.addAll(toMediaItems(items));
                    relevantTitle = BrowseHelperKt.getTitle(shelf);
                }
            }
        }

        // The channels: every tab with a picture is a channel ("All" and headings have none). YouTube lists its top
        // channels first and then every channel again A–Z, so a list longer than the number of different channels
        // has a top part: everything before the last (number of channels) entries.
        List<TabRenderer> channelTabs = new ArrayList<>();
        for (TabRenderer tab : tabs) {
            if (BrowseHelperKt.getThumbnails(tab) != null && BrowseHelperKt.getBrowseId(tab) != null) channelTabs.add(tab);
        }
        Set<String> ids = new HashSet<>();
        for (TabRenderer tab : channelTabs) ids.add(BrowseHelperKt.getBrowseId(tab));
        int distinct = ids.size();
        List<Channel> top = new ArrayList<>();
        List<Channel> az = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int split = channelTabs.size() - distinct;
        for (int i = 0; i < channelTabs.size(); i++) {
            TabRenderer tab = channelTabs.get(i);
            Channel channel = new Channel(new TabMediaItem(tab, MediaGroup.TYPE_CHANNEL_UPLOADS), BrowseHelperKt.getBrowseId(tab));
            if (i < split) {
                top.add(channel);
            } else if (seen.add(channel.channelId)) {
                az.add(channel);
            }
        }
        if (az.size() != distinct) {
            // Not laid out the way described above: no top part, just everyone once.
            top.clear();
            az.clear();
            seen.clear();
            for (TabRenderer tab : channelTabs) {
                String id = BrowseHelperKt.getBrowseId(tab);
                if (seen.add(id)) az.add(new Channel(new TabMediaItem(tab, MediaGroup.TYPE_CHANNEL_UPLOADS), id));
            }
        }
        Collections.sort(az, (a, b) -> name(a).compareTo(name(b)));
        if (relevant.isEmpty() && shorts.isEmpty() && az.isEmpty()) return null;
        return new SubscriptionsPage(relevant, relevantTitle, shorts, top, az);
    }

    private static String name(Channel c) {
        String title = c.item.getTitle();
        return title == null ? "" : title.toLowerCase(Locale.ROOT);
    }

    private static List<MediaItem> toMediaItems(List<ItemWrapper> items) {
        List<MediaItem> out = new ArrayList<>();
        for (ItemWrapper item : items) {
            if (item == null || CommonHelperKt.isEmpty(item)) continue;
            out.add(new WrapperMediaItem(item));
        }
        return out;
    }
}
