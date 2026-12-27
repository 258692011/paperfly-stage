-- Independent of the Android workspace library. Apply only to the feedback database.
CREATE TABLE IF NOT EXISTS tickets (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  owner TEXT NOT NULL,
  nonce TEXT NOT NULL,
  kind TEXT NOT NULL CHECK(kind IN ('bug','idea','other')),
  message TEXT NOT NULL,
  device TEXT NOT NULL,
  state TEXT NOT NULL DEFAULT 'new' CHECK(state IN ('new','active','done')),
  reply TEXT NOT NULL DEFAULT '',
  created INTEGER NOT NULL DEFAULT (unixepoch()),
  revision INTEGER NOT NULL DEFAULT 0,
  UNIQUE(owner,nonce)
);
CREATE INDEX IF NOT EXISTS inbox ON tickets(owner,id);
CREATE TABLE IF NOT EXISTS daily (day TEXT PRIMARY KEY, total INTEGER NOT NULL);
CREATE TRIGGER IF NOT EXISTS intake AFTER INSERT ON tickets BEGIN
  INSERT INTO daily(day,total) VALUES(date('now'),1)
    ON CONFLICT(day) DO UPDATE SET total = total+1;
  SELECT CASE WHEN (SELECT total FROM daily WHERE day=date('now')) > 1500
    THEN RAISE(ABORT,'daily_limit') END;
END;
-- An indexed lookup of at most the 21 newest rows, even for a long-lived installation.
CREATE TRIGGER IF NOT EXISTS owner_intake AFTER INSERT ON tickets BEGIN
  SELECT CASE WHEN (
    SELECT created FROM tickets WHERE owner=NEW.owner ORDER BY id DESC LIMIT 1 OFFSET 20
  ) >= unixepoch('now','start of day') THEN RAISE(ABORT,'daily_limit') END;
END;
