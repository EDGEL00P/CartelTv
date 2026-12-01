# Photo credits

Holiday hero photos in `app/src/main/res/drawable-nodpi/`. All are from Unsplash under the
[Unsplash License](https://unsplash.com/license): free for commercial use, no permission needed, attribution
appreciated. None is an Unsplash+ (paid) image. They were cropped and re-encoded to the Home widget's 2.24:1 at
1920x856. The holiday photos show no people as subject; the opt-in glamour set is listed below. The four
greeting photos that were credited here are no longer in the tree (`theme_greeting_*` names a card, not an
image), so their rows are gone.

| File | Photographer | Source |
|---|---|---|
| hl_bonfire_night.jpg | Georgiana Pop (Avram) | https://unsplash.com/photos/time-lapse-photography-of-a-burning-bonfire-surrounded-by-people-in-a-camp-gASJ-p0Mblw |
| hl_boxing_day.jpg | Monika Stawowy | https://unsplash.com/photos/tied-mat-on-plant-Jfj8TLJoqJg |
| hl_christmas.jpg | freestocks | https://unsplash.com/photos/shallow-focus-photography-of-red-bauble-on-christmas-tree--Qf9JKLysUg |
| hl_easter.jpg | Bianca Ackermann | https://unsplash.com/photos/red-green-and-yellow-floral-egg-decors-cdWOVKUo4KI |
| hl_halloween.jpg | David Menidrey | https://unsplash.com/photos/jack-olantern-MYRG0ptGh50 |
| hl_lunar_new_year.jpg | Elvir K | https://unsplash.com/photos/orange-paper-lanterns-during-night-time-0y6Y56Pw6DA |
| hl_national_day.jpg | Anthony Da Cruz | https://unsplash.com/photos/photography-of-fireworks-during-nighttime-Tdm8mnRWLSc |
| hl_new_year.jpg | kazuend | https://unsplash.com/photos/fireworks-at-night-tsMVvBbpyGM |
| hl_new_years_eve.jpg | Laura Ockel | https://unsplash.com/photos/closeup-photo-of-fireworks-EvZMjKMe90E |
| hl_remembrance.jpg | Javier Cañada | https://unsplash.com/photos/field-of-red-flowers-during-golden-hour-lpqgCtnyhjw |
| hl_st_patrick.jpg | Olena Shmahalo | https://unsplash.com/photos/green-leaves-on-brown-brick-kuF-KjyNgZU |
| hl_thanksgiving.jpg | Tim Mossholder | https://unsplash.com/photos/orange-pumpkins-151jUk8Y4gY |
| hl_valentine.jpg | Ivan Jevtic | https://unsplash.com/photos/shallow-focus-photography-of-red-rose-p7mo8-CG5Gs |

Holiday glamour photos (`hl_glam_*`), shown on the Home widget only when Glamour photos is on and never on kids
profiles. They are from Pexels under the [Pexels License](https://www.pexels.com/license/). The widget now loads
the full frame from the Pexels CDN (`images.pexels.com/photos/<id>/pexels-photo-<id>.jpeg?w=1920`, Coil disk and
memory cache) so it crops to its own slot at any display size; the bundled 1920x856 cuts listed here are the
placeholder and the offline fallback. The bundled cuts were re-cropped to 1920x1080 for the new widget.

| File | Photographer | Source |
|---|---|---|
| hl_glam_bonfire_night.jpg | (Pexels) | https://www.pexels.com/photo/29289732/ |
| hl_glam_boxing_day.jpg | (Pexels) | https://www.pexels.com/photo/1128258/ |
| hl_glam_christmas.jpg | Vika Glitter | https://www.pexels.com/photo/6243427/ |
| hl_glam_easter.jpg | Vika Glitter | https://www.pexels.com/photo/6554175/ |
| hl_glam_halloween.jpg | Luis Pelegrin | https://www.pexels.com/photo/40225378/ |
| hl_glam_lunar_new_year.jpg | Thể Phạm | https://www.pexels.com/photo/30534182/ |
| hl_glam_new_year.jpg | Ferdinand Studio | https://www.pexels.com/photo/5454902/ |
| hl_glam_new_years_eve.jpg | Pavel Danilyuk | https://www.pexels.com/photo/6405831/ |
| hl_glam_st_patrick.jpg | (Pexels) | https://www.pexels.com/photo/15854447/ |
| hl_glam_valentine.jpg | Billy Van Tran | https://www.pexels.com/photo/12995317/ |

## Glamour wallpapers

The opt-in set (Settings → "Glamour photos", off by default, never on a restricted profile) is from Pexels
under the [Pexels License](https://www.pexels.com/license/): free for commercial use, no permission needed,
attribution appreciated. The set is adult women in holiday costume, swimwear or lingerie, none of it nude. The
wallpapers (`app/src/main/assets/wallpapers/<theme>/glamour/`) are 1920x1080, with the figure on the right and the
backdrop continued to the left.

| File | Photographer | Source |
|---|---|---|
| default/glamour/spring.jpg | Slava Kol | https://www.pexels.com/photo/34146000/ |
| default/glamour/autumn.jpg | Bruno Gobo | https://www.pexels.com/photo/4477252/ |
| spring/glamour/spring.jpg | Slava Kol | https://www.pexels.com/photo/34146010/ |
| autumn/glamour/autumn.jpg | Bruno Gobo | https://www.pexels.com/photo/4477252/ |
| summer/glamour/summer.jpg | Andrea Piacquadio | https://www.pexels.com/photo/3756687/ |
| winter/glamour/winter.jpg | Guilherme Simão | https://www.pexels.com/photo/32286032/ |
| christmas/glamour/christmas.jpg | Vika Glitter | https://www.pexels.com/photo/6243427/ |
| halloween/glamour/halloween.jpg | Luis Pelegrin | https://www.pexels.com/photo/40225378/ |
| valentines/glamour/valentines.jpg | Billy Van Tran | https://www.pexels.com/photo/12995317/ |
| easter/glamour/easter.jpg | Vika Glitter | https://www.pexels.com/photo/6554175/ |
| new_year/glamour/fireworks.jpg | Ferdinand Studio | https://www.pexels.com/photo/5454902/ |
| lunar_new_year/glamour/lunar_new_year.jpg | Thể Phạm | https://www.pexels.com/photo/30534182/ |
| diwali/glamour/diwali.jpg | (Pexels) | https://www.pexels.com/photo/20040951/ |

Scene wallpapers in `app/src/main/assets/wallpapers/<theme>/scene/`, cropped to 16:9 and resized to 1920x1080. Sources and licenses vary; cropped/resized files are modifications where noted.

| File | Photographer / author | Source | License |
|---|---|---|---|
| default/scene/spring_day.jpg | Kseniya Petukhova | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| default/scene/spring_night.jpg | Twinkling Lights | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| default/scene/autumn_day.jpg | Jeff Hopper | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| default/scene/autumn_night.jpg | Jamison McAndie | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| spring/scene/spring_day.jpg | Kseniya Petukhova | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| spring/scene/spring_night.jpg | Twinkling Lights | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| autumn/scene/autumn_day.jpg | Jeff Hopper | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| autumn/scene/autumn_night.jpg | Jamison McAndie | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| summer/scene/day.jpg | Thomas Kelley | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| summer/scene/night.jpg | Ben White | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| winter/scene/day.jpg | Jaxon Stevens | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| winter/scene/night.jpg | Vincent Guth | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| christmas/scene/christmas.jpg | Jez Timms | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| new_year/scene/fireworks.jpg | Edewaa Foster | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| halloween/scene/halloween.jpg | Lesly B. Juarez | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| valentines/scene/valentines.jpg | Anders Jilden | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| easter/scene/easter.jpg | Thomas Cigolla | Wikimedia Commons (originally Unsplash) | CC0 1.0 |
| diwali/scene/diwali_night.jpg | siddarth varanasi | https://commons.wikimedia.org/wiki/File:Diya_for_Diwali.jpg | CC BY 2.0 (cropped/resized) |
| lunar_new_year/scene/lunar_new_year_night.jpg | Formulax | https://commons.wikimedia.org/wiki/File:Red_lanterns.JPG | CC BY-SA 2.0 (cropped/resized) |
| eid/scene/eid_night.jpg | AMISOM Public Information | https://commons.wikimedia.org/wiki/File:Eid_al-Fitr_celebrations,_Somalia;_June_2019_(12).jpg | CC0 1.0 (cropped/resized) |

The Australian scenes are from Pexels under the [Pexels License](https://www.pexels.com/license/), cropped to 16:9
and resized to 1920x1080. Pexels photo pages refuse automated reads, so the photographers are not recorded yet.

| File | Photographer | Source |
|---|---|---|
| australia_day/scene/australia_day.jpg | (Pexels) | https://www.pexels.com/photo/36837760/ |
| anzac_day/scene/anzac_day.jpg | (Pexels) | https://www.pexels.com/photo/12807445/ |
| kings_birthday/scene/kings_birthday.jpg | (Pexels) | https://www.pexels.com/photo/15831202/ |
| melbourne_cup/scene/melbourne_cup.jpg | (Pexels) | https://www.pexels.com/photo/34665172/ |
| labour_day/scene/labour_day.jpg | (Pexels) | https://www.pexels.com/photo/27694455/ |
