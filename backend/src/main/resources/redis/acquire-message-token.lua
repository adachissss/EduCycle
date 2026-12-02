-- 每个令牌按 window_millis 个单位存储，每毫秒补充 capacity 个单位。
local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local window_millis = tonumber(ARGV[2])
local max_units = capacity * window_millis

local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
local state = redis.call('HMGET', key, 'units', 'updated_at')
local updated_at = tonumber(state[2]) or now
now = math.max(now, updated_at)
local elapsed = math.min(now - updated_at, window_millis)
local units = math.min(max_units, (tonumber(state[1]) or max_units) + elapsed * capacity)

if units < window_millis then
    return 0
end

redis.call('HSET', key, 'units', units - window_millis, 'updated_at', now)
redis.call('PEXPIRE', key, window_millis)
return 1
