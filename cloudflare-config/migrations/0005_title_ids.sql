-- « Titre du catalogue → identifiant TMDB », partagé entre les appareils (télé et téléphone classent avec les mêmes notes).
-- year = 0 : année inconnue. L'id croissant sert à ne relire que les nouveautés. Le premier appareil gagne (UNIQUE).
CREATE TABLE IF NOT EXISTS title_ids (
  id    INTEGER PRIMARY KEY AUTOINCREMENT,
  kind  TEXT    NOT NULL CHECK (kind IN ('movie', 'tv')),
  title TEXT    NOT NULL,
  year  INTEGER NOT NULL,
  tmdb  INTEGER NOT NULL,
  UNIQUE (kind, title, year)
);
