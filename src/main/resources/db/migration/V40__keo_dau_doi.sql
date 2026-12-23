-- Kèo đấu đội: chủ sân mở kèo cho 2 đội (mỗi chỗ là một đội, đội trưởng trả nửa tiền sân).
ALTER TABLE play_matches ADD COLUMN team_match BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE play_matches ADD COLUMN team_size INT NULL;
ALTER TABLE play_match_members ADD COLUMN team_name VARCHAR(60) NULL;
ALTER TABLE play_match_members ADD COLUMN team_players INT NULL;
-- Set kèo đấu đội: đội thách đấu khai số người của đội mình.
ALTER TABLE team_invites ADD COLUMN team_players INT NULL;
