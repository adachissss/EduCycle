-- data.sql · 种子数据（系统通知账号、面交点示例、公告、首批品类）
-- 幂等：重启不重复插入（配合 spring.sql.init.mode: always）

-- 系统通知账号：仅用于写入业务系统消息（聊天通知），不可登录、不参与交易
insert into app_user (username, password_hash, nickname, auth_status, account_status, role, is_demo)
values ('system', '!', '系统通知', 'VERIFIED', 'DISABLED', 'STUDENT', true)
on conflict (username) do nothing;

insert into meeting_place (name, area, note) values
  ('图书馆前广场', '主校区', '示例面交点，正式运营前替换为真实面交点'),
  ('学生事务楼大厅', '主校区', '示例面交点，正式运营前替换为真实面交点')
on conflict (name) do nothing;

insert into notice (title, content, is_current) values
  ('校园租售平台交易与租赁须知',
   '1. 仅向本校认证用户开放，发布商品保证权属真实。
2. 禁止违禁品、假冒伪劣、诱导站外交易。
3. 面交当面清点，租出与归还均拍照留痕、签电子交接单。
4. 平台不代收货款、不设余额、不托管押金，不作价款担保与司法裁定。
5. 租赁损坏按交接记录协商，平台不裁定赔偿金额。
6. 违规对应分级处置，用户可申诉并提交凭证。
7. 涉诈、涉人身安全、涉违法，平台停号并移交学校或公安。', true)
on conflict (is_current) where (is_current = true) do nothing;

insert into category (code, name, sale_enabled, rental_enabled, attribute_schema, handover_template, reference_price, sort) values
 ('TEXTBOOK', '教材教辅', true, true,
  '[{"key":"title","label":"书名","type":"text","required":true},
    {"key":"isbn","label":"ISBN","type":"text","required":false},
    {"key":"edition","label":"版次","type":"text","required":false},
    {"key":"publisher","label":"出版社","type":"text","required":false}]',
  '["核对书名与版次一致","检查有无缺页、破损","检查有无笔记或标注","检查随书讲义/资料是否齐全"]',
  '{"saleRange":[200,15000],"dailyRentRange":[100,500]}', 1),
 ('FORMAL_WEAR', '面试正装', true, true,
  '[{"key":"size","label":"尺码","type":"select","options":["XS","S","M","L","XL","XXL","3XL"],"required":true},
    {"key":"color","label":"颜色","type":"text","required":false}]',
  '["检查污渍、异味","检查纽扣、拉链、里衬","核对尺码与颜色","检查衣架/防尘袋等配件"]',
  '{"saleRange":[3000,30000],"dailyRentRange":[500,1500]}', 2),
 ('DIGITAL_ACCESSORY', '数码配件', true, true,
  '[{"key":"brand","label":"品牌","type":"text","required":true},
    {"key":"model","label":"型号","type":"text","required":false},
    {"key":"interface","label":"接口","type":"select","options":["USB-C","Lightning","USB-A","其他"],"required":false}]',
  '["检查外观破损","检查接口完好","检查数据线/包装等配件","通电测试基本功能"]',
  '{"saleRange":[500,20000],"dailyRentRange":[200,1000]}', 3)
on conflict (code) do nothing;
