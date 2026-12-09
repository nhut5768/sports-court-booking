-- Giấy tờ xác minh chủ sân: hai mặt CCCD và giấy phép kinh doanh. Lưu riêng trong CSDL,
-- chỉ admin và chính chủ sân xem được; không đi qua thư mục ảnh công khai.
CREATE TABLE owner_documents (
  id BIGINT NOT NULL AUTO_INCREMENT,
  owner_id BIGINT NOT NULL,
  kind VARCHAR(20) NOT NULL,
  content_type VARCHAR(40) NOT NULL,
  original_name VARCHAR(120) NULL,
  size_bytes INT NOT NULL,
  content LONGBLOB NOT NULL,
  uploaded_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT uq_owner_document UNIQUE (owner_id, kind),
  CONSTRAINT fk_owner_document_owner FOREIGN KEY (owner_id) REFERENCES accounts(id)
) ENGINE=InnoDB;
