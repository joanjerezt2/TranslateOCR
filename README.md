# TranslateOCR

## License
(c) 2027-2030 Joan Jerez
GPL 3

(c) 2026 Joan Jerez, ToBeIT
GPL 3

(c) 2023 - 2024 Joan Jerez, UOC
GPL 3

Portions of code:
(c) 2025 - 2026 David Ventura 
GPL 3

(c) 2014 - 2016 Mikel Artetxe 
GPL 3

Application icon:
(c) 2008 - 2014 The Oxygen Team
LGPL 3

This project includes third party libraries; please see libraries/ for copyright details pertaining to them.

## Language pairs (Apertium)

Main page: https://wiki.apertium.org/wiki/Main_Page

List of language pairs: https://wiki.apertium.org/wiki/List_of_language_pairs

### Romanic

1. [x] Spanish <-\> Catalan             `2.2.0`
2. [x] French <-\> Catalan               `1.10.0`
3. [x] Spanish <-\> Portuguese      `1.1.6`
4. [x] Catalan <-\> Italian                `1.1.0`
5. [x] French <-\> Spanish             `0.9.4`
6. [x] Romanian <-\> Catalan        `1.0.0`
7. [x] Portuguese <-\> Catalan      `0.10.1`

### Nordic

1. [x] Swedish <-\> Danish             `0.8.1`
2. [x] Danish <-\> Norwegian        `1.5.1`
3. [x] Swedish <-\> Norwegian      `0.4.0`

## Language support (Firefox Translation)

Main page: https://mozilla.github.io/translations/

List of models trained: https://mozilla.github.io/translations/model-registry/

### English 
1. [ ] Afrikaans <-\> English
2. [ ] Albanian -\> English
3. [ ] Arabic <-\> English
4. [ ] Azerbaijani <- English
5. [ ] Bangla <-\> English
6. [ ] Basque <-\> English
7. [ ] Bosnian <-\> English
8. [ ] Bulgarian <-\> English
9. [ ] Catalan <-\> English
10. [ ] Chinese <-\> English
11. [ ] Croatian <- English
12. [ ] Czech <-\> English
13. [ ] Danish <-\> English
14. [ ] Dutch <-\> English
15. [ ] Estonian <-\> English
16. [ ] Finnish <-\> English
17. [ ] French <-\> English
18. [ ] Galician <-\> English
19. [ ] German <-\> English
20. [ ] Greek <-\> English
21. [ ] Gujarati <-\> English
22. [ ] Hebrew <-\> English
23. [ ] Hindi <-\> English
24. [ ] Hungarian <-\> English
25. [ ] Iceland <-\> English
26. [ ] Indonesian <-\> English
27. [ ] Italian <-\> English
28. [ ] Japanese <-\> English
29. [ ] Kannada <-\> English
30. [ ] Korean <-\> English
31. [ ] Latvian <-\> English
32. [ ] Lithuanian <-\> English
33. [ ] Malay <-\> English
34. [ ] Malayalam <-\> English
35. [ ] Marathi <-\> English
36. [ ] Norwegian <-\> English
37. [ ] Norwegian Bökmal <-\> English
38. [ ] Persian <-\> English
39. [ ] Polish <-\> English
40. [ ] Portuguese <-\> English
41. [ ] Romanian <-\> English
42. [ ] Russian <-\> English
43. [ ] Serbian <-\> English
44. [ ] Slovak <-\> English
45. [ ] Slovenian <-\> English
46. [ ] Spanish <-\> English
47. [ ] Swedish <-\> English
48. [ ] Tamil <-\> English
49. [ ] Telugu <-\> English
50. [ ] Thai <-\> English
51. [ ] Traditional Chinese <-\> English
52. [ ] Turkish <-\> English
53. [ ] Ukrainian <-\> English
54. [ ] Urdu <-\> English
55. [ ] Vietnamese <-\> English

## Language support (Tesseract OCR)

Several languages are supported in different versions of Tesseract: https://tesseract-ocr.github.io/tessdoc/Data-Files-in-different-versions.html

In TranslateOCR, we will support only English [eng].

## Language support (eSpeak NG)

`$ espeak-ng --voices`

1. [ ] Belarusian
2. [ ] Bulgarian
3. [ ] Catalan
4. [ ] Danish
5. [ ] English
6. [ ] French
7. [ ] Icelandic
8. [ ] Italian
9. [ ] Macedonian
10. [ ] Norwegian
11. [ ] Portuguese
12. [ ] Romanian
13. [ ] Russian
14. [ ] Serbo-Croatian
15. [ ] Slovenian
16. [ ] Spanish
17. [ ] Ukrainian
18. [ ] Welsh

## Language support (MMS)

All languages supported: https://dl.fbaipublicfiles.com/mms/asr/mms1b_all_langs.html

## Planning

### Phase 1: Update dependencies & test

Latest SDK

### Phase 2: Dictionaries compatible with lttoolbox-java

Compile Appium dictionaries using last commit or version compatible with lttoolbox-java.

### Phase 3: Add eSpeak library

espeak-ng: https://github.com/espeak-ng/espeak-ng/tree/master/android

### Phase 4: Add Bergamot Translator

Firefox Translations: https://firefox-source-docs.mozilla.org/toolkit/components/translations/resources/03_bergamot.html

