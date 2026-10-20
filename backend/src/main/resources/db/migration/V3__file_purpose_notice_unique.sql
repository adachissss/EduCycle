-- 文件用途落库与公告唯一性（01 §2.2）；迁移脚本只增不改，此版本对已执行旧 V1 的库补齐列与约束

alter table file_object add column purpose varchar(32);
update file_object fo
set purpose = upper(fa.business_type)
from file_attachment fa
where fa.file_id = fo.id;
update file_object set purpose = 'ITEM_IMAGE' where purpose is null;
alter table file_object alter column purpose set not null;
alter table file_object add constraint ck_file_purpose check (purpose in ('ITEM_IMAGE','HANDOVER_PHOTO','HANDOVER_VIDEO',
    'VERIFICATION_PROOF','EVIDENCE','CHAT_IMAGE','AVATAR'));

create unique index uk_notice_current on notice (is_current) where is_current = true;
