
## Final picks (user asked for "wow factor", 2026-11-30)
Round-2 mocks viewed. PICK=FILE arguments for `holiday.py final dl out`:
newyear2/0=hl_new_year lunar2/6=hl_lunar_new_year valentine/6=hl_valentine stpatrick2/3=hl_st_patrick
easter/12:0:-1:1.25=hl_easter national2/5:1=hl_national_day halloween/5:-0.5=hl_halloween
thanksgiving2/7=hl_thanksgiving christmas/2=hl_christmas newyearseve2/17=hl_new_years_eve
bonfire/13:-0.4=hl_bonfire_night boxing2/16=hl_boxing_day remembrance/5:1=hl_remembrance
Next: run final, inspect the 13 outputs, then the project edits listed above (nothing in the project is edited yet).
## Applied 13:55: drawables swapped, HolidayArt.kt 1:1, NOTICE, photo-credits.md, strings.xml, Wallpapers.kt comment edited by scratchpad scripts/apply.py. Next: bash .agents/gradle claude-holidayphotos :app:compileDebugKotlin, then SHIELD check.
## Applied 14:00: drawables swapped (21 old hl_ files removed, 13 new), HolidayArt.kt 1:1, NOTICE, photo-credits.md, strings.xml, Wallpapers.kt comment. Next: bash .agents/gradle claude-holidayphotos :app:compileDebugKotlin, then SHIELD check.

## 14:10 state
:app:compileDebugKotlin BUILD SUCCESSFUL with the scenic swap (one earlier run failed with an error never captured; reruns pass). Not on the SHIELD yet.
New user request mid-turn: "Search online for Sexy Revealing women based on holidays using all sources not just pexels beause those images suck".
Reading (mine): a better opt-in glamour set for the holiday widget; scenic set stays the default and for kids profiles.
The old hl_glam_*.jpg and the glamourPhoto() code were removed by the swap above; both are in git HEAD (tracked) if wanted back.
Searching Unsplash (free licence only) into dl/search/search_glam_<holiday>.json, sheets dl/search/sheet_glam_<holiday>.jpg.
User steer 14:30: 'they look too tamed', then 'Sexy untamed action shots'. Extra searches: hot_* (lingerie/swimwear by colour) and act_* (dance, water, fire, party) in dl/search. Rule kept (mine): lingerie/swimwear, no nudity, no young-looking models.
User steer 14:40: 'Search online for More Adult only verison'. Added adult_a/adult_b searches (Unsplash free licence: implied nude, topless, sheer). Limit (mine): free-licence stock only, nothing from adult sites, no sex acts, no young-looking models. Nude picks would contradict settings_glamour_photos_desc/photo-credits 'none of it nude': ask user before wiring.
