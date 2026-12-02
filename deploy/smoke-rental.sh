#!/usr/bin/env bash
# 租赁约定冒烟（Phase 1/2 回归）：
# 商品→会话→约定试算/提交→物主确认→占用+款项+订单会话→驳回/撤回/超时→出售对照→列表过滤→后台约定。
# 依赖：docker educycle-mysql 运行中；后端 8080 已启动；测试账号密码统一 Test123456。
# 用法：bash deploy/smoke-rental.sh（自动清理上一轮「冒烟%」数据）
set -u
BASE=http://127.0.0.1:8080/api/v1
db() {
  docker exec -i educycle-mysql sh -c '
    MYSQL_PWD="$MYSQL_PASSWORD" exec mysql --user="$MYSQL_USER" --database="$MYSQL_DATABASE" \
      --default-character-set=utf8mb4 --batch --skip-column-names "$@"
  ' sh "$@"
}
query() { db --execute="$1"; }
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "ok   $1"; }
bad() { FAIL=$((FAIL+1)); echo "FAIL $1"; }
check() { if eval "$2"; then ok "$1"; else bad "$1"; fi; }
jget() { # jget <dot.path>（stdin 为 JSON）
  python3 -c '
import sys, json
try:
    d = json.load(sys.stdin)
except Exception:
    sys.exit(0)
for k in sys.argv[1].split("."):
    if d is None: break
    d = d[int(k)] if isinstance(d, list) else (d.get(k) if isinstance(d, dict) else None)
sys.stdout.write("" if d is None else str(d))
' "$1"
}
code_of() { jget code; }
login() { # LOGIN 限流 5 次/分钟/IP：被限则退避重试
  local i body tok
  for i in 1 2 3 4 5 6; do
    body=$(curl -s -X POST $BASE/auth/login -H 'Content-Type: application/json' \
      -d "{\"username\":\"$1\",\"password\":\"Test123456\"}")
    tok=$(echo "$body" | jget accessToken)
    [ -n "$tok" ] && { echo "$tok"; return; }
    sleep 12
  done
}
api() { # api <token> <method> <path> [json]
  local tok=$1 m=$2 p=$3 body=${4:-}
  if [ -n "$body" ]; then
    curl -s -X "$m" "$BASE$p" -H "Authorization: Bearer $tok" -H 'Content-Type: application/json' -d "$body"
  else
    curl -s -X "$m" "$BASE$p" -H "Authorization: Bearer $tok"
  fi
}

# —— 清理历史冒烟数据（先子表后主表；fund_record 自引用两遍删） ——
db <<'SQL' >/dev/null 2>&1
begin;
create temporary table smoke_item_ids as
  select id from item where title like '冒烟%';
create temporary table smoke_order_ids as
  select id from trade_order where item_id in (select id from smoke_item_ids)
     or order_no like 'SMK%';
create temporary table smoke_conv_ids as
  select id from conversation where item_id in (select id from smoke_item_ids)
     or order_id in (select id from smoke_order_ids);
delete from item_occupancy where item_id in (select id from smoke_item_ids)
    or order_id in (select id from smoke_order_ids);
delete from order_event where order_id in (select id from smoke_order_ids);
delete from order_change where order_id in (select id from smoke_order_ids);
delete from handover_confirmation where handover_id in
  (select id from handover_record where order_id in (select id from smoke_order_ids));
delete from handover_record where order_id in (select id from smoke_order_ids);
delete from fund_confirmation where fund_id in
  (select id from fund_record where order_id in (select id from smoke_order_ids));
delete from service_ledger where fund_id in
  (select id from fund_record where order_id in (select id from smoke_order_ids));
delete from service_ledger where order_id in (select id from smoke_order_ids);
delete child from fund_record child
join fund_record parent on child.against_fund_id = parent.id
join smoke_order_ids orders on orders.id = parent.order_id;
delete from fund_record where order_id in (select id from smoke_order_ids);
delete from review where order_id in (select id from smoke_order_ids);
delete from case_record where order_id in (select id from smoke_order_ids);
delete from chat_message where conversation_id in (select id from smoke_conv_ids);
delete from conversation_read where conversation_id in (select id from smoke_conv_ids);
delete from notification where (ref_type = 'ORDER' and ref_id in (select id from smoke_order_ids))
    or (ref_type = 'ITEM' and ref_id in (select id from smoke_item_ids));
delete from conversation where id in (select id from smoke_conv_ids);
delete from trade_order where id in (select id from smoke_order_ids);
delete from item where id in (select id from smoke_item_ids);
commit;
SQL

ADMIN=$(login admin); OWNER=$(login stu_smoke); RENTER=$(login stu09test)
check "login admin"  '[ -n "$ADMIN" ]'
check "login owner"  '[ -n "$OWNER" ]'
check "login renter" '[ -n "$RENTER" ]'

PLACE_ID=$(query "select id from meeting_place where active order by id limit 1")
CAT_ID=$(query "select id from category where code='TEXTBOOK' limit 1")
check "fixtures place/category" '[ -n "$PLACE_ID" ] && [ -n "$CAT_ID" ]'

TOMORROW=$(date -d "+1 day" +%F)
MEET=$(date -u -d "+1 day 10:00" +%FT10:00:00Z)
mk_rent_item() { # $1=名称
  api "$OWNER" POST /items "{\"title\":\"冒烟$1\",\"categoryId\":\"$CAT_ID\",\"conditionGrade\":\"LIKE_NEW\",\"description\":\"smoke\",\"forSale\":false,\"forRent\":true,\"dailyRentCents\":1500,\"minRentDays\":1,\"maxRentDays\":30,\"depositCents\":2000,\"serviceFeeCents\":0,\"attrs\":{\"title\":\"smoke\"},\"submit\":true}" | jget id
}
approve() { api "$ADMIN" POST "/admin/items/$1/approve" >/dev/null 2>&1; }

# —— A 商品发布 + 审核 ——
ITEM_A=$(mk_rent_item A); ITEM_B=$(mk_rent_item B); ITEM_C=$(mk_rent_item C); ITEM_E=$(mk_rent_item E); ITEM_F=$(mk_rent_item F)
ITEM_D=$(api "$OWNER" POST /items "{\"title\":\"冒烟D\",\"categoryId\":\"$CAT_ID\",\"conditionGrade\":\"LIKE_NEW\",\"description\":\"smoke\",\"forSale\":true,\"salePriceCents\":9900,\"forRent\":false,\"attrs\":{\"title\":\"smoke\"},\"submit\":true}" | jget id)
check "A six items published" '[ -n "$ITEM_A" ] && [ -n "$ITEM_B" ] && [ -n "$ITEM_C" ] && [ -n "$ITEM_D" ] && [ -n "$ITEM_E" ] && [ -n "$ITEM_F" ]'
for it in "$ITEM_A" "$ITEM_B" "$ITEM_C" "$ITEM_D" "$ITEM_E" "$ITEM_F"; do approve "$it"; done
N_AVAIL=$(query "select count(*) from item where id in ($ITEM_A,$ITEM_B,$ITEM_C,$ITEM_D,$ITEM_E,$ITEM_F) and availability='AVAILABLE'")
check "A items approved AVAILABLE" '[ "$N_AVAIL" = "6" ]'

# —— B 会话 + 约定试算/提交 ——
CONV=$(api "$RENTER" POST /conversations "{\"kind\":\"ITEM\",\"itemId\":\"$ITEM_A\"}" | jget id)
check "B item conversation" '[ -n "$CONV" ]'
AG_L=$(api "$RENTER" GET "/conversations/$CONV/rental-agreements")
check "B no pending yet" '[ "$(echo "$AG_L" | jget currentPending)" = "" ]'

QU=$(api "$RENTER" POST "/conversations/$CONV/rental-agreements/quote" "{\"startDate\":\"$TOMORROW\",\"rentDays\":3,\"baseRentCents\":4500,\"depositCents\":2000,\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"agreementNote\":\"冒烟\"}")
check "B quote dueAtHandover=6500" '[ "$(echo "$QU" | jget dueAtHandoverCents)" = "6500" ]'
check "B quote returnDueDate" '[ "$(echo "$QU" | jget returnDueDate)" = "$(date -d "+4 day" +%F)" ]'

SUB1=$(api "$RENTER" POST "/conversations/$CONV/rental-agreements" "{\"startDate\":\"$TOMORROW\",\"rentDays\":3,\"baseRentCents\":4500,\"depositCents\":2000,\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"agreementNote\":\"冒烟\",\"expectedTotals\":{\"dueAtHandoverCents\":6500,\"dueAtReturnCents\":0,\"depositCents\":2000},\"idempotencyKey\":\"smoke-key-A-1\"}")
ORD_A=$(echo "$SUB1" | jget id)
check "B agreement PENDING_RESPONSE" '[ -n "$ORD_A" ] && [ "$(echo "$SUB1" | jget stage)" = "PENDING_RESPONSE" ]'
check "B item AVAILABLE while pending" '[ "$(query "select availability from item where id=$ITEM_A")" = "AVAILABLE" ]'

SUB1B=$(api "$RENTER" POST "/conversations/$CONV/rental-agreements" "{\"startDate\":\"$TOMORROW\",\"rentDays\":3,\"baseRentCents\":4500,\"depositCents\":2000,\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"expectedTotals\":{\"dueAtHandoverCents\":6500,\"dueAtReturnCents\":0,\"depositCents\":2000},\"idempotencyKey\":\"smoke-key-A-2\"}")
check "B duplicate pending → AGREEMENT_EXISTS" '[ "$(echo "$SUB1B" | code_of)" = "AGREEMENT_EXISTS" ]'

Q_R=$(api "$RENTER" POST /orders/quote "{\"itemId\":\"$ITEM_A\",\"orderType\":\"RENTAL\",\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\"}")
check "B /orders/quote RENTAL → negotiation" '[ "$(echo "$Q_R" | code_of)" = "RENTAL_NEGOTIATION_REQUIRED" ]'

AG_O=$(api "$OWNER" GET "/conversations/$CONV/rental-agreements")
check "B owner sees pending" '[ "$(echo "$AG_O" | jget currentPending.id)" = "$ORD_A" ]'
check "B owner actions accept/reject" '[ "$(echo "$AG_O" | jget currentPending.allowedActions.0)" = "accept" ]'
AG_R=$(api "$RENTER" GET "/conversations/$CONV/rental-agreements")
check "B renter action withdraw" '[ "$(echo "$AG_R" | jget currentPending.allowedActions.0)" = "withdraw" ]'

SUB_BAD=$(api "$RENTER" POST "/conversations/$CONV/rental-agreements" "{\"startDate\":\"$TOMORROW\",\"rentDays\":3,\"baseRentCents\":4500,\"depositCents\":2000,\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"expectedTotals\":{\"dueAtHandoverCents\":1,\"dueAtReturnCents\":0,\"depositCents\":2000},\"idempotencyKey\":\"smoke-key-A-3\"}")
check "B QUOTE_CHANGED on mismatch" '[ "$(echo "$SUB_BAD" | code_of)" = "QUOTE_CHANGED" ]'

# —— C 物主确认 → 占用 + 款项 + 订单会话 ——
api "$OWNER" POST "/orders/$ORD_A/accept" >/dev/null
check "C accept → AWAITING_HANDOVER" '[ "$(query "select stage from trade_order where id=$ORD_A")" = "AWAITING_HANDOVER" ]'
check "C item OCCUPIED" '[ "$(query "select availability from item where id=$ITEM_A")" = "OCCUPIED" ]'
FUNDS=$(query "select group_concat(concat(fund_type, ':', amount_cents) order by id separator ',') from fund_record where order_id=$ORD_A")
check "C funds RENT+DEPOSIT created" '[[ "$FUNDS" == *"RENT:4500"* && "$FUNDS" == *"DEPOSIT:2000"* ]]'
N_OC=$(query "select count(*) from conversation where order_id=$ORD_A and kind='ORDER'")
check "C order conversation created" '[ "$N_OC" = "1" ]'
OD=$(api "$RENTER" GET "/orders/$ORD_A")
check "C detail sourceConversationId" '[ "$(echo "$OD" | jget sourceConversationId)" = "$CONV" ]'
check "C detail orderConversationId" '[ -n "$(echo "$OD" | jget orderConversationId)" ]'

FID1=$(query "select id from fund_record where order_id=$ORD_A and fund_type='RENT' limit 1")
api "$RENTER" POST "/funds/$FID1/declare" '{}' >/dev/null
api "$OWNER"  POST "/funds/$FID1/confirm" '{}' >/dev/null
N_CONF=$(query "select count(*) from fund_confirmation where fund_id=$FID1 and state='CONFIRMED'")
check "C fund declare+confirm" '[ "$N_CONF" = "1" ]'

MYI=$(api "$OWNER" GET "/items/mine?status=occupied&page=0&size=50")
OCC_ORD=$(echo "$MYI" | python3 -c "
import sys, json
for it in json.load(sys.stdin)['items']:
    if it['id'] == '$ITEM_A':
        print(it.get('occupyingOrderId') or '')
" 2>/dev/null)
check "C my-items occupyingOrderId" '[ "$OCC_ORD" = "$ORD_A" ]'

LDEF=$(api "$RENTER" GET "/items?availability=available&size=50" | python3 -c "
import sys, json
print(any(i['id'] == '$ITEM_A' for i in json.load(sys.stdin)['items']))")
LOCC=$(api "$RENTER" GET "/items?availability=occupied&size=50" | python3 -c "
import sys, json
print(any(i['id'] == '$ITEM_A' for i in json.load(sys.stdin)['items']))")
LALL=$(api "$RENTER" GET "/items?availability=all&size=50" | python3 -c "
import sys, json
print(any(i['id'] == '$ITEM_A' for i in json.load(sys.stdin)['items']))")
check "C list available hides occupied" '[ "$LDEF" = "False" ]'
check "C list occupied shows item" '[ "$LOCC" = "True" ]'
check "C list all shows item" '[ "$LALL" = "True" ]'

# —— D 驳回（商品 B） ——
CONV_B=$(api "$RENTER" POST /conversations "{\"kind\":\"ITEM\",\"itemId\":\"$ITEM_B\"}" | jget id)
SUB_B=$(api "$RENTER" POST "/conversations/$CONV_B/rental-agreements" "{\"startDate\":\"$TOMORROW\",\"rentDays\":2,\"baseRentCents\":3000,\"depositCents\":2000,\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"expectedTotals\":{\"dueAtHandoverCents\":5000,\"dueAtReturnCents\":0,\"depositCents\":2000},\"idempotencyKey\":\"smoke-key-B-1\"}" | jget id)
api "$OWNER" POST "/orders/$SUB_B/reject" '{"reason":"时间冲突"}' >/dev/null
check "D reject → CANCELLED" '[ "$(query "select stage from trade_order where id=$SUB_B")" = "CANCELLED" ]'
check "D item B stays AVAILABLE" '[ "$(query "select availability from item where id=$ITEM_B")" = "AVAILABLE" ]'

# —— E 撤回（商品 C） ——
CONV_C=$(api "$RENTER" POST /conversations "{\"kind\":\"ITEM\",\"itemId\":\"$ITEM_C\"}" | jget id)
SUB_C=$(api "$RENTER" POST "/conversations/$CONV_C/rental-agreements" "{\"startDate\":\"$TOMORROW\",\"rentDays\":2,\"baseRentCents\":3000,\"depositCents\":2000,\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"expectedTotals\":{\"dueAtHandoverCents\":5000,\"dueAtReturnCents\":0,\"depositCents\":2000},\"idempotencyKey\":\"smoke-key-C-1\"}" | jget id)
api "$RENTER" POST "/orders/$SUB_C/withdraw" >/dev/null
check "E withdraw → CANCELLED" '[ "$(query "select stage from trade_order where id=$SUB_C")" = "CANCELLED" ]'
check "E item C stays AVAILABLE" '[ "$(query "select availability from item where id=$ITEM_C")" = "AVAILABLE" ]'
SUB_C2=$(api "$RENTER" POST "/conversations/$CONV_C/rental-agreements" "{\"startDate\":\"$TOMORROW\",\"rentDays\":2,\"baseRentCents\":3000,\"depositCents\":2000,\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"expectedTotals\":{\"dueAtHandoverCents\":5000,\"dueAtReturnCents\":0,\"depositCents\":2000},\"idempotencyKey\":\"smoke-key-C-2\"}" | jget id)
check "E resubmit after withdraw" '[ -n "$SUB_C2" ] && [ "$SUB_C2" != "$SUB_C" ]'
api "$RENTER" POST "/orders/$SUB_C2/withdraw" >/dev/null

# —— F 待响应上限（maxPendingOrders=3） ——
P_B=$(api "$RENTER" POST "/conversations/$CONV_B/rental-agreements" "{\"startDate\":\"$TOMORROW\",\"rentDays\":2,\"baseRentCents\":3000,\"depositCents\":2000,\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"expectedTotals\":{\"dueAtHandoverCents\":5000,\"dueAtReturnCents\":0,\"depositCents\":2000},\"idempotencyKey\":\"smoke-key-L-1\"}" | jget id)
P_C=$(api "$RENTER" POST "/conversations/$CONV_C/rental-agreements" "{\"startDate\":\"$TOMORROW\",\"rentDays\":2,\"baseRentCents\":3000,\"depositCents\":2000,\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"expectedTotals\":{\"dueAtHandoverCents\":5000,\"dueAtReturnCents\":0,\"depositCents\":2000},\"idempotencyKey\":\"smoke-key-L-2\"}" | jget id)
CONV_E=$(api "$RENTER" POST /conversations "{\"kind\":\"ITEM\",\"itemId\":\"$ITEM_E\"}" | jget id)
P_E=$(api "$RENTER" POST "/conversations/$CONV_E/rental-agreements" "{\"startDate\":\"$TOMORROW\",\"rentDays\":2,\"baseRentCents\":3000,\"depositCents\":2000,\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"expectedTotals\":{\"dueAtHandoverCents\":5000,\"dueAtReturnCents\":0,\"depositCents\":2000},\"idempotencyKey\":\"smoke-key-L-3\"}" | jget id)
check "F three pending created" '[ -n "$P_B" ] && [ -n "$P_C" ] && [ -n "$P_E" ]'
CONV_F=$(api "$RENTER" POST /conversations "{\"kind\":\"ITEM\",\"itemId\":\"$ITEM_F\"}" | jget id)
P_F=$(api "$RENTER" POST "/conversations/$CONV_F/rental-agreements" "{\"startDate\":\"$TOMORROW\",\"rentDays\":2,\"baseRentCents\":3000,\"depositCents\":2000,\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"expectedTotals\":{\"dueAtHandoverCents\":5000,\"dueAtReturnCents\":0,\"depositCents\":2000},\"idempotencyKey\":\"smoke-key-L-4\"}")
check "F 4th → PENDING_ORDER_LIMIT" '[ "$(echo "$P_F" | code_of)" = "PENDING_ORDER_LIMIT" ]'
api "$RENTER" POST "/orders/$P_B/withdraw" >/dev/null
P_F2=$(api "$RENTER" POST "/conversations/$CONV_F/rental-agreements" "{\"startDate\":\"$TOMORROW\",\"rentDays\":2,\"baseRentCents\":3000,\"depositCents\":2000,\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"expectedTotals\":{\"dueAtHandoverCents\":5000,\"dueAtReturnCents\":0,\"depositCents\":2000},\"idempotencyKey\":\"smoke-key-L-5\"}" | jget id)
check "F resubmit ok after one withdraw" '[ -n "$P_F2" ]'
for p in "$P_C" "$P_E" "$P_F2"; do api "$RENTER" POST "/orders/$p/withdraw" >/dev/null; done

# —— G 出售对照 ——
SALE_QU=$(api "$RENTER" POST /orders/quote "{\"itemId\":\"$ITEM_D\",\"orderType\":\"SALE\",\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\"}")
SALE_DUE=$(echo "$SALE_QU" | jget dueAtHandoverCents)
SALE_ORD=$(api "$RENTER" POST /orders "{\"itemId\":\"$ITEM_D\",\"orderType\":\"SALE\",\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"expectedTotals\":{\"dueAtHandoverCents\":$SALE_DUE,\"dueAtReturnCents\":0,\"depositCents\":0},\"idempotencyKey\":\"smoke-key-D-1\"}" | jget id)
check "G sale order created" '[ -n "$SALE_ORD" ]'
check "G item D OCCUPIED on create" '[ "$(query "select availability from item where id=$ITEM_D")" = "OCCUPIED" ]'
api "$OWNER" POST "/orders/$SALE_ORD/accept" >/dev/null
check "G sale accepted" '[ "$(query "select stage from trade_order where id=$SALE_ORD")" = "AWAITING_HANDOVER" ]'

# —— H 超时自动取消（deadline 推到过去，accept 惰性触发） ——
CONV_H=$(api "$RENTER" POST /conversations "{\"kind\":\"ITEM\",\"itemId\":\"$ITEM_E\"}" | jget id)
SUB_H=$(api "$RENTER" POST "/conversations/$CONV_H/rental-agreements" "{\"startDate\":\"$TOMORROW\",\"rentDays\":2,\"baseRentCents\":3000,\"depositCents\":2000,\"meetingPlaceId\":\"$PLACE_ID\",\"meetingTime\":\"$MEET\",\"expectedTotals\":{\"dueAtHandoverCents\":5000,\"dueAtReturnCents\":0,\"depositCents\":2000},\"idempotencyKey\":\"smoke-key-H-1\"}" | jget id)
db <<SQL >/dev/null 2>&1
begin;
update trade_order set response_deadline_at = current_timestamp(6) - interval 1 minute where id = $SUB_H;
commit;
SQL
EXPC=$(api "$OWNER" POST "/orders/$SUB_H/accept")
check "H accept after deadline → ORDER_RESPONSE_EXPIRED" '[ "$(echo "$EXPC" | code_of)" = "ORDER_RESPONSE_EXPIRED" ]'
check "H order CANCELLED" '[ "$(query "select stage from trade_order where id=$SUB_H")" = "CANCELLED" ]'

# —— I 后台：约定记录（只读） ——
AGM=$(api "$ADMIN" GET "/admin/conversations/$CONV/rental-agreements")
check "I admin agreement list" '[ "$(echo "$AGM" | jget records.total)" = "1" ]'
CONV_I=$(api "$RENTER" POST /conversations "{\"kind\":\"ITEM\",\"itemId\":\"$ITEM_D\"}" | jget id)
AGM2=$(api "$ADMIN" GET "/admin/conversations/$CONV_I/rental-agreements")
check "I admin list empty conv" '[ "$(echo "$AGM2" | jget records.total)" = "0" ]'

echo "----------------------------------------"
echo "PASS=$PASS FAIL=$FAIL"
[ "$FAIL" = "0" ]
