package com.myhobbyislearning.fibersocial.events

/**
 * Golden fixture: trimmed capture of a real group page, with identifying values replaced by
 * invented ones (Example Fiber Circle,
 * 2026-07-02) with 26 events in its `#upcoming_events` box, plus a decoy event link
 * outside the box to exercise selector scoping. Canonical copy:
 * `docs/samples/group_page_events.html` — keep the two in sync.
 */
internal val GROUP_PAGE_HTML = """
<!DOCTYPE html>
<!-- Trimmed capture of https://www.ravelry.com/groups/example-fiber-circle-2 (2026-07-02).
     Page chrome removed; the #upcoming_events box keeps Ravelry's markup (real usernames,
     venues and group names replaced by invented values). A decoy event link outside
     the box exercises selector scoping. -->
<html>
<head><title>Ravelry: Example Fiber Circle</title></head>
<body>
<div class="page_title">Example Fiber Circle</div>
<div class="box" id="about">
<div class="box_contents">
We are a hyper-local group in Springfield, WA. See also
<a href="https://www.ravelry.com/events/some-unrelated-event">this unrelated event link outside the box</a>.
</div>
</div>
<div class="box" id="upcoming_events" style="margin-top: 10px;">
<div class="box_title">
<img alt="" aria-hidden="true" class="inline icon_16 o-icon--events o-icon o-icon--xs" src="./Ravelry_ Example Fiber Circle_files/events.svg">
upcoming events
</div>
<div class="box_contents">
<div style="clear:both;" class="c_d"></div>
<div id="events" style="padding-left: 5px;">
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/sunday-circle-at-example-brewing-10">Sunday Circle at Example Brewing</a>
</div>
<div class="when">
July  5, 2026
@
 1:00 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/sunday-circle-at-example-brewing-10/people">1 person</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-39">Wednesday HH at Example Taproom</a>
</div>
<div class="when">
July  8, 2026
@
 5:30 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-39/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/saturday-morning-coffee-at-example-espresso">Saturday Morning Coffee at Example Espresso</a>
</div>
<div class="when">
July 11, 2026
@
 9:30 AM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/saturday-morning-coffee-at-example-espresso/people">1 person</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-40">Wednesday HH at Example Taproom</a>
</div>
<div class="when">
July 15, 2026
@
 5:30 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-40/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/sunday-circle-at-efc-6">Sunday Circle at EFC</a>
</div>
<div class="when">
July 19, 2026
@
 1:00 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/sunday-circle-at-efc-6/people">1 person</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-41">Wednesday HH at Example Taproom</a>
</div>
<div class="when">
July 22, 2026
@
 5:30 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-41/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/saturday-morning-coffee-at-example-espresso-2">Saturday Morning Coffee at Example Espresso</a>
</div>
<div class="when">
July 25, 2026
@
 9:30 AM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/saturday-morning-coffee-at-example-espresso-2/people">1 person</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-42">Wednesday HH at Example Taproom</a>
</div>
<div class="when">
July 29, 2026
@
 5:30 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-42/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/sunday-circle-at-example-brewing-11">Sunday Circle at Example Brewing</a>
</div>
<div class="when">
August  2, 2026
@
 1:00 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/sunday-circle-at-example-brewing-11/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-43">Wednesday HH at Example Taproom</a>
</div>
<div class="when">
August  5, 2026
@
 5:30 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-43/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/saturday-morning-coffee-at-example-espresso-3">Saturday Morning Coffee at Example Espresso</a>
</div>
<div class="when">
August  8, 2026
@
 9:30 AM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/saturday-morning-coffee-at-example-espresso-3/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-44">Wednesday HH at Example Taproom</a>
</div>
<div class="when">
August 12, 2026
@
 5:30 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-44/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/sunday-circle-at-efc-7">Sunday Circle at EFC</a>
</div>
<div class="when">
August 16, 2026
@
 1:00 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/sunday-circle-at-efc-7/people">1 person</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-45">Wednesday HH at Example Taproom</a>
</div>
<div class="when">
August 19, 2026
@
 5:30 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-45/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/saturday-morning-coffee-at-example-espresso-4">Saturday Morning Coffee at Example Espresso</a>
</div>
<div class="when">
August 22, 2026
@
 9:30 AM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/saturday-morning-coffee-at-example-espresso-4/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-46">Wednesday HH at Example Taproom</a>
</div>
<div class="when">
August 26, 2026
@
 5:30 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-46/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/sunday-circle-at-example-brewing-12">Sunday Circle at Example Brewing</a>
</div>
<div class="when">
August 30, 2026
@
 1:00 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/sunday-circle-at-example-brewing-12/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-47">Wednesday HH at Example Taproom</a>
</div>
<div class="when">
September  2, 2026
@
 5:30 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-47/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/saturday-morning-coffee-at-example-espresso-5">Saturday Morning Coffee at Example Espresso</a>
</div>
<div class="when">
September  5, 2026
@
 9:30 AM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/saturday-morning-coffee-at-example-espresso-5/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-48">Wednesday HH at Example Taproom</a>
</div>
<div class="when">
September  9, 2026
@
 5:30 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-48/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/sunday-circle-at-example-brewing-13">Sunday Circle at Example Brewing</a>
</div>
<div class="when">
September 13, 2026
@
 1:00 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/sunday-circle-at-example-brewing-13/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-49">Wednesday HH at Example Taproom</a>
</div>
<div class="when">
September 16, 2026
@
 5:30 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-49/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/saturday-morning-coffee-at-example-espresso-6">Saturday Morning Coffee at Example Espresso</a>
</div>
<div class="when">
September 19, 2026
@
 9:30 AM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/saturday-morning-coffee-at-example-espresso-6/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-50">Wednesday HH at Example Taproom</a>
</div>
<div class="when">
September 23, 2026
@
 5:30 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-50/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/sunday-circle-at-efc-8">Sunday Circle at EFC</a>
</div>
<div class="when">
September 27, 2026
@
 1:00 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/sunday-circle-at-efc-8/people">0 people</a>
</div>
</div>
<div class="event" style="margin-bottom: 1em;">
<div class="what" style="font-size: 1.1em;">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-51">Wednesday HH at Example Taproom</a>
</div>
<div class="when">
September 30, 2026
@
 5:30 PM
</div>
<div class="who">
<a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-51/people">0 people</a>
</div>
</div>
</div>
</div>
</div>
</body>
</html>
"""
