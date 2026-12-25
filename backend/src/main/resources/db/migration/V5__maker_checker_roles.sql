ALTER TABLE app_user DROP CONSTRAINT ck_app_user_role;

UPDATE app_user SET role = 'MAKER' WHERE role = 'NHAN_VIEN';
UPDATE app_user SET role = 'CHECKER' WHERE role = 'QUAN_LY';

ALTER TABLE app_user
    ADD CONSTRAINT ck_app_user_role CHECK (role IN ('MAKER', 'CHECKER'));
