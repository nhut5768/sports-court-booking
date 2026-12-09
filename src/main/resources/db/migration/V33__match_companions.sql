-- Người chơi vào kèo có thể dẫn thêm người đi cùng: mỗi người đi cùng chiếm thêm một chỗ và trả một phần tiền sân.
ALTER TABLE play_match_members ADD COLUMN guests INTEGER NOT NULL DEFAULT 0;
ALTER TABLE play_match_members ADD CONSTRAINT ck_play_member_guests CHECK (guests >= 0 AND guests <= 19);
