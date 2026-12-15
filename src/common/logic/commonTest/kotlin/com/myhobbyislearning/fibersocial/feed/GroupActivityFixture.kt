package com.myhobbyislearning.fibersocial.feed

/**
 * A real group Activity page, trimmed and anonymised. Canonical copy:
 * `docs/samples/group_activity_page.html` — keep the two in sync.
 *
 * Page 1 of 40 for `example-fiber-circle`, requested with all eight type filters.
 * Chrome, scripts, styles and 31 of the 40 items were removed. What remains is real Ravelry
 * markup — structure, URL shapes, CSS classes and parsed attributes untouched — with every
 * personal value (usernames, item/designer names, photo upload paths, activity ids, the
 * group permalink) replaced by an invented one, local-file image refs pointed back at remote
 * URLs, and the base64 colour-placeholder backgrounds dropped for size.
 *
 * What it covers, deliberately:
 * - the four activity types observed on real items (`projects`, `stash`, `queue`, `favorites`)
 *   — all rendered as `div.project`, which is why the container class can't discriminate;
 * - both possessive-username forms — `knitter_alpha's …` and `spindlewhales' …`, the latter
 *   a username already ending in s;
 * - favorites/queued items targeting `/patterns/library/…`, which carry no username in the URL;
 * - a live `<a class="next_page">` paginator.
 *
 * Last-page and malformed-item markup are inline in the tests instead, since they can't
 * coexist with this page in one capture.
 */
internal const val GROUP_ACTIVITY_PAGE_HTML = """<!-- Trimmed from a real Ravelry group Activity page:
     GET /groups/browse/activity/{permalink}?page=1&type_1=1..type_8=1
     Page chrome, scripts, styles and 31 of 40 items removed. The markup structure, URL
     shapes, CSS classes and parsed attributes are Ravelry's; every personal value
     (usernames, item and designer names, photo upload paths, activity ids, the group
     permalink) is replaced by an invented one, local-file image refs are pointed back at
     remote URLs and base64 placeholder backgrounds are dropped for size.
     Covers the four activity types observed on real items, plus both possessive-username
     forms (including a username ending in s). Last-page/edge-case markup lives inline in
     the tests instead. -->
<html><body>
<div class="page_links"><div class="previous_page previous_page--empty">&nbsp;</div><div class="pagination"><span aria-current="page" class="page_bar__current">1</span> <a href="https://www.ravelry.com/groups/browse/activity/example-fiber-circle?page=2&type_1=1&type_2=1&type_3=1&type_4=1&type_5=1&type_6=1&type_7=1&type_8=1" class="page_bar__page">2</a> <span class="ellipsis">...</span> <a href="https://www.ravelry.com/groups/browse/activity/example-fiber-circle?page=40&type_1=1&type_2=1&type_3=1&type_4=1&type_5=1&type_6=1&type_7=1&type_8=1" class="page_bar__page">40</a> <span class="pagination__last_page">of 40</span><select class="page_bar__hopper hopper" id="hopper_1" onkeydown="R.utils.loadHopper(this, 1, 40, &quot;?type_1=1&type_2=1&type_3=1&type_4=1&type_5=1&type_6=1&type_7=1&type_8=1&page=&quot;);" onmouseover="R.utils.loadHopper(this, 1, 40, &quot;?type_1=1&type_2=1&type_3=1&type_4=1&type_5=1&type_6=1&type_7=1&type_8=1&page=&quot;);" onchange="navigateWithSelect(this);"><option></option></select><label class="page_bar__hopper__label" for="hopper_1" aria-label="Jump to a page"></label></div><a href="https://www.ravelry.com/groups/browse/activity/example-fiber-circle?page=2&type_1=1&type_2=1&type_3=1&type_4=1&type_5=1&type_6=1&type_7=1&type_8=1" class="next_page"><span class="rsp_hidden">Next</span> →</a></div>
<div id="recent_activity">
<div class="project" style="position: relative; ">
<div class="photo_border framed_photo photo_170"><div class="photo_frame photo_170__frame photo_frame--with_placeholder" style=""><a class="photo photo_170__photo" href="https://www.ravelry.com/people/yarnfox/stash/sample-star-cluster-3" id="activity_800000009" style="background-image: url(&#39;https://images4-f.ravelrycache.com/uploads/yarnfox/500000008/image_small.jpg&#39;); background-position: -5px -85px; background-repeat: no-repeat;"></a></div></div>
<img alt="" aria-hidden="true" class="icon activity_icon icon_16 o-icon--stash o-icon o-icon--xs" src="https://static.ravelry.com/assets/icons/stash.svg">
<div class="details">
<a href="https://www.ravelry.com/people/yarnfox/stash/sample-star-cluster-3" id="activity_800000009_link">yarnfox stashed Sample Star Cluster</a>
<span class="touched">less than a minute ago</span>
</div>
</div>
<div class="project" style="position: relative; ">
<div class="photo_border framed_photo photo_170"><div class="photo_frame photo_170__frame photo_frame--with_placeholder" style=""><a class="photo photo_170__photo" href="https://www.ravelry.com/patterns/library/sample-shawl-5" id="activity_800000008" style="background-image: url(&#39;https://images4-f.ravelrycache.com/uploads/beispielstrick/500000001/webp/photo_0_small_best_fit.webp#JPG&#39;); background-position: 0px -50px; background-repeat: no-repeat;"></a></div></div>
<img alt="" aria-hidden="true" class="icon activity_icon icon_16 o-icon--favorites o-icon o-icon--xs" src="https://static.ravelry.com/assets/icons/favorites.svg">
<div class="details">
<a href="https://www.ravelry.com/patterns/library/sample-shawl-5" id="activity_800000008_link">woolbat42 favorited Sample Shawl by Jörn Beispiel</a>
<span class="touched">about 1 hour ago</span>
</div>
</div>
<div class="project" style="position: relative; ">
<div class="photo_border framed_photo photo_170"><div class="photo_frame photo_170__frame photo_frame--with_placeholder" style=""><a class="photo photo_170__photo" href="https://www.ravelry.com/patterns/library/sample-raglan" id="activity_800000007" style="background-image: url(&#39;https://images4-f.ravelrycache.com/uploads/loopfinch/500000002/IMG_0001_small_best_fit.jpeg&#39;); background-position: -4px -110px; background-repeat: no-repeat;"></a></div></div>
<img alt="" aria-hidden="true" class="icon activity_icon icon_16 o-icon--favorites o-icon o-icon--xs" src="https://static.ravelry.com/assets/icons/favorites.svg">
<div class="details">
<a href="https://www.ravelry.com/patterns/library/sample-raglan" id="activity_800000007_link">skeinsparrow favorited Sample Raglan by Pia Exemplar</a>
<span class="touched">about 1 hour ago</span>
</div>
</div>
<div class="project" style="position: relative; ">
<div class="photo_border framed_photo photo_170"><div class="photo_frame photo_170__frame photo_frame--with_placeholder" style=""><a class="photo photo_170__photo" href="https://www.ravelry.com/patterns/library/sample-cardigan-2" id="activity_800000006" style="background-image: url(&#39;https://images4-f.ravelrycache.com/uploads/exampleknitdk/500000003/sample_cardigan_fig_tweed2_small_best_fit.jpg&#39;); background-position: 0px -72px; background-repeat: no-repeat;"></a></div></div>
<img alt="" aria-hidden="true" class="icon activity_icon icon_16 o-icon--favorites o-icon o-icon--xs" src="https://static.ravelry.com/assets/icons/favorites.svg">
<div class="details">
<a href="https://www.ravelry.com/patterns/library/sample-cardigan-2" id="activity_800000006_link">skeinsparrow favorited Sample Cardigan by ExampleKnit</a>
<span class="touched">about 1 hour ago</span>
</div>
</div>
<div class="project" style="position: relative; ">
<div class="photo_border framed_photo photo_170"><div class="photo_frame photo_170__frame photo_frame--with_placeholder" style=""><a class="photo photo_170__photo" href="https://www.ravelry.com/patterns/library/harbor-tote" id="activity_800000005" style="background-image: url(&#39;https://images4-f.ravelrycache.com/uploads/tinkerlark/500000004/webp/IMG_0002-01_small_best_fit.webp#jpg&#39;); background-position: 2px -90px; background-repeat: no-repeat;"></a></div></div>
<img alt="" aria-hidden="true" class="icon activity_icon icon_16 o-icon--queue o-icon o-icon--xs" src="https://static.ravelry.com/assets/icons/queue.svg">
<div class="details">
<a href="https://www.ravelry.com/patterns/library/harbor-tote" id="activity_800000005_link">purlpanda queued HARBOR Tote by Mia Beispiel</a>
<span class="touched">about 2 hours ago</span>
</div>
</div>
<div class="project" style="position: relative; ">
<div class="photo_border framed_photo photo_170"><div class="photo_frame photo_170__frame photo_frame--with_placeholder" style=""><a class="photo photo_170__photo" href="https://www.ravelry.com/patterns/library/sample-top--dress" id="activity_800000004" style="background-image: url(&#39;https://images4-f.ravelrycache.com/uploads/plumeexample/500000005/ExampleLook_c_Photog-75_small_best_fit.jpg&#39;); background-position: 0px -53px; background-repeat: no-repeat;"></a></div></div>
<img alt="" aria-hidden="true" class="icon activity_icon icon_16 o-icon--queue o-icon o-icon--xs" src="https://static.ravelry.com/assets/icons/queue.svg">
<div class="details">
<a href="https://www.ravelry.com/patterns/library/sample-top--dress" id="activity_800000004_link">cablemoth queued Sample Top &amp; Dress by Léa Exemplar</a>
<span class="touched">about 3 hours ago</span>
</div>
</div>
<div class="project" style="position: relative; ">
<div class="photo_border framed_photo photo_170"><div class="photo_frame photo_170__frame photo_frame--with_placeholder" style=""><a class="photo photo_170__photo" href="https://www.ravelry.com/projects/knitter_alpha/example-dove-v-neck" id="activity_800000003" style="background-image: url(&#39;https://images4-g.ravelrycache.com/uploads/knitter_alpha/500000006/image-0_small.jpg&#39;); background-position: -5px -85px; background-repeat: no-repeat;"></a></div></div>
<img alt="" aria-hidden="true" class="icon activity_icon icon_16 o-icon--projects o-icon o-icon--xs" src="https://static.ravelry.com/assets/icons/projects.svg">
<div class="details">
<a href="https://www.ravelry.com/projects/knitter_alpha/example-dove-v-neck" id="activity_800000003_link">knitter_alpha's Example Dove V-neck</a>
<span class="touched">about 19 hours ago</span>
</div>
</div>
<div class="project" style="position: relative; ">
<div class="photo_border framed_photo photo_170"><div class="photo_frame photo_170__frame photo_frame--with_placeholder" style=""><a class="photo photo_170__photo" href="https://www.ravelry.com/projects/spindlewhales/sample-striped-beanie" id="activity_800000002" style="background-image: url(&#39;https://images4-g.ravelrycache.com/uploads/spindlewhales/500000009/IMG_0003_small.jpg&#39;); background-position: -3px -70px; background-repeat: no-repeat;"></a></div></div>
<img alt="" aria-hidden="true" class="icon activity_icon icon_16 o-icon--projects o-icon o-icon--xs" src="https://static.ravelry.com/assets/icons/projects.svg">
<div class="details">
<a href="https://www.ravelry.com/projects/spindlewhales/sample-striped-beanie" id="activity_800000002_link">spindlewhales' Sample Striped Beanie</a>
<span class="touched">about 20 hours ago</span>
</div>
</div>
<div class="project" style="position: relative; ">
<div class="photo_border framed_photo photo_170"><div class="photo_frame photo_170__frame photo_frame--with_placeholder" style=""><a class="photo photo_170__photo" href="https://www.ravelry.com/people/stashgoblin/stash/sample-linen-quill" id="activity_800000001" style="background-image: url(&#39;https://images4-g.ravelrycache.com/uploads/stashgoblin/500000007/Screenshot_0001_small_best_fit.png&#39;); background-position: 0px -51px; background-repeat: no-repeat;"></a></div></div>
<img alt="" aria-hidden="true" class="icon activity_icon icon_16 o-icon--stash o-icon o-icon--xs" src="https://static.ravelry.com/assets/icons/stash.svg">
<div class="details">
<a href="https://www.ravelry.com/people/stashgoblin/stash/sample-linen-quill" id="activity_800000001_link">stashgoblin stashed Sample Linen Quill</a>
<span class="touched">about 22 hours ago</span>
</div>
</div>
</div>
</body></html>
"""
