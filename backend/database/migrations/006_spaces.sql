CREATE TABLE IF NOT EXISTS spaces (
 id INT AUTO_INCREMENT PRIMARY KEY,
 name VARCHAR(100) NOT NULL,
 description VARCHAR(2000) NOT NULL DEFAULT '',
 visibility ENUM('PUBLIC','PRIVATE') NOT NULL DEFAULT 'PUBLIC',
 owner_id INT NOT NULL,
 archived_at DATETIME(3) NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 FOREIGN KEY (owner_id) REFERENCES users(id),
 INDEX idx_space_visibility (visibility, archived_at, id)
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS space_members (
 space_id INT NOT NULL,
 user_id INT NOT NULL,
 role ENUM('OWNER','ADMIN','MEMBER') NOT NULL DEFAULT 'MEMBER',
 joined_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY (space_id,user_id),
 FOREIGN KEY (space_id) REFERENCES spaces(id) ON DELETE CASCADE,
 FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS space_join_requests (
 space_id INT NOT NULL,
 user_id INT NOT NULL,
 status ENUM('PENDING','APPROVED','REJECTED') NOT NULL DEFAULT 'PENDING',
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY (space_id,user_id),
 FOREIGN KEY (space_id) REFERENCES spaces(id) ON DELETE CASCADE,
 FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS space_posts (
 id INT AUTO_INCREMENT PRIMARY KEY,
 space_id INT NOT NULL,
 author_id INT NOT NULL,
 body TEXT NOT NULL,
 edited_at DATETIME(3) NULL,
 deleted_at DATETIME(3) NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 FOREIGN KEY (space_id) REFERENCES spaces(id) ON DELETE CASCADE,
 FOREIGN KEY (author_id) REFERENCES users(id),
 INDEX idx_space_post (space_id,id)
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS space_comments (
 id INT AUTO_INCREMENT PRIMARY KEY,
 post_id INT NOT NULL,
 author_id INT NOT NULL,
 body TEXT NOT NULL,
 edited_at DATETIME(3) NULL,
 deleted_at DATETIME(3) NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 FOREIGN KEY (post_id) REFERENCES space_posts(id) ON DELETE CASCADE,
 FOREIGN KEY (author_id) REFERENCES users(id),
 INDEX idx_post_comment (post_id,id)
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS user_notifications (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 user_id INT NOT NULL,
 space_id INT NOT NULL,
 actor_id INT NOT NULL,
 kind VARCHAR(30) NOT NULL,
 resource_id BIGINT NOT NULL,
 read_at DATETIME(3) NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
 FOREIGN KEY (space_id) REFERENCES spaces(id) ON DELETE CASCADE,
 UNIQUE KEY uq_notification_resource (user_id,space_id,kind,resource_id),
 INDEX idx_user_notification (user_id,id)
) ENGINE=InnoDB;
