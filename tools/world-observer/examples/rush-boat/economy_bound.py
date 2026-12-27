"""Time-expanded resource and construction model for a Fish Rush Boat start."""

import argparse
from bisect import bisect_left, bisect_right
from collections import defaultdict
from dataclasses import dataclass
from math import ceil, floor, isfinite
from pathlib import Path
import sys
import tomllib

import numpy as np
from scipy.optimize import Bounds, LinearConstraint, linprog, milp
from scipy.sparse import coo_matrix


CHAIN = ("risso", "minke", "bryde", "sei")
SOLVER_LIMIT_EXIT = 3
FACTORIES = {
    "graphite-press", "multi-press", "silicon-smelter", "silicon-crucible",
    "kiln", "plastanium-compressor", "phase-weaver", "surge-smelter",
    "cryofluid-mixer", "pyratite-mixer", "pulverizer",
}
LIQUIDS = {"water", "oil", "cryofluid"}
LOGISTICS = {
    "mine": {"conveyor": 5},
    "plant": {"conveyor": 3, "power-node": 0.5},
    "pump": {"conduit": 3},
    "generator": {"power-node": 0.5},
    "harbor": {"unloader": 2, "titanium-conveyor": 5},
}


def full_site_work(work):
    return max(1, ceil(work * 60 - 1e-5)) / 60


def vector(text):
    return {key: float(value) for key, value in (item.split("=") for item in text.split(",") if item)}


class Inputs:
    def __init__(self, path):
        self.blocks, self.stock, self.units = {}, {}, {}
        self.deposits, self.sites, self.boost, self.mine = {}, {}, {}, {}
        self.drills, self.pumps, self.craft, self.fuels = {}, {}, {}, defaultdict(list)
        self.zone = defaultdict(dict)
        self.start_power = 0
        for line in path.read_text().splitlines():
            kind, *row = line.split("\t")
            match kind:
                case "rules":
                    self.rules = tuple(map(float, row))
                case "initial" | "deposit" | "site" | "boost" | "mine" | "pump":
                    tables = {"initial": self.stock, "deposit": self.deposits, "site": self.sites,
                              "boost": self.boost, "mine": self.mine, "pump": self.pumps}
                    tables[kind][row[0]] = float(row[1])
                case "prior-power":
                    self.start_power += float(row[0])
                case "zone":
                    self.zone[row[0]][row[1]] = float(row[2])
                case "block":
                    name, work, size, boost, power, cost = row
                    self.blocks[name] = float(work), int(size), boost == "true", float(power), vector(cost)
                case "unit":
                    name, block, seconds, cost, liquid, rate = row
                    self.units[name] = block, float(seconds), vector(cost), {liquid: float(rate)} if liquid != "-" else {}
                case "drill":
                    self.drills[row[0], row[1]] = tuple(map(float, row[2:]))
                case "thermal":
                    self.thermal = float(row[1])
                case "craft":
                    self.craft[row[0]] = vector(row[1])
                case "fuel":
                    self.fuels[row[0]].append(vector(row[2]))
                case _:
                    raise ValueError(f"Unknown native input record {kind}")


@dataclass(frozen=True)
class Site:
    name: str
    block: str
    work: float
    bill: dict
    boost: bool
    flows: tuple
    footprint: tuple = ()


def sites(data, mode, harbor):
    terrain = mode != "ideal"
    result = {}

    def add(name, block, group, flows=(), footprint=()):
        work, _, boost, power, bill = data.blocks[block]
        bill = bill.copy()
        if mode == "delivery":
            work = full_site_work(work)
            for fitting, count in LOGISTICS[group].items():
                extra_work, _, _, _, extra_bill = data.blocks[fitting]
                work += count * full_site_work(extra_work)
                for resource, amount in extra_bill.items():
                    bill[resource] = bill.get(resource, 0) + count * amount
        result[name] = Site(name, block, work, bill, boost,
                            tuple(dict(flow, power=flow.get("power", 0) - power) for flow in flows), footprint)

    for (block, ore), (rate, boost, water) in data.drills.items():
        size = data.blocks[block][1]
        coverage = data.sites.get(f"{block}:{ore}", 0) if terrain else min(size ** 2, data.deposits.get(ore, 0))
        if coverage:
            add(f"{block}:{ore}", block, "mine",
                [{ore: coverage * rate}, {ore: coverage * rate * boost, "water": -water}],
                (ore, coverage))
    for block, rate in data.pumps.items():
        size = data.blocks[block][1]
        for liquid in ("water", "oil"):
            coverage = data.sites.get(f"{block}:{liquid}", 0) if terrain else min(size ** 2, data.deposits[liquid])
            if coverage:
                add(f"{block}:{liquid}", block, "pump", [{liquid: coverage * rate}], (liquid, coverage))
    heat = data.sites["thermal-generator"] if terrain else 3
    add("thermal-generator", "thermal-generator", "generator", [{"power": heat * data.thermal}], ("heat", heat))
    for block, flows in data.fuels.items():
        add(block, block, "generator", flows)
    for block in sorted(FACTORIES):
        flow = data.craft[block].copy()
        if block == "silicon-crucible":
            heat = data.sites[block] if terrain else 1 / 0.15
            factor = 1 + min(1, 0.15 * heat)
            hot = {item: amount * factor for item, amount in flow.items()}
            hot["silicon"] *= factor
            add(block, block, "plant", [flow])
            add(f"{block}:hot", block, "plant", [hot], ("heat", heat))
        else:
            add(block, block, "plant", [flow])
    for block in sorted({data.units[unit][0] for unit in (*CHAIN, "mono")}):
        add(block, block, "harbor")
    if harbor:
        add(harbor, harbor, "plant")
    return result


class SolverLimit(RuntimeError):
    pass


class Program:
    def __init__(self):
        self.cost, self.bounds, self.rows, self.rhs, self.integrality = [], [], [], [], []

    def var(self, cost=0, upper=None, integer=False):
        index = len(self.cost)
        self.cost.append(cost)
        self.bounds.append((0, upper))
        self.integrality.append(int(integer))
        return index

    def le(self, terms, rhs):
        self.rows.append(terms)
        self.rhs.append(rhs)

    def solve(self, seconds):
        rows, cols, entries = [], [], []
        for i, row in enumerate(self.rows):
            for column, value in row.items():
                if value:
                    rows.append(i)
                    cols.append(column)
                    entries.append(value)
        matrix = coo_matrix((entries, (rows, cols)), shape=(len(self.rows), len(self.cost))).tocsc()
        if any(self.integrality):
            upper = [np.inf if high is None else high for _, high in self.bounds]
            return milp(self.cost, integrality=self.integrality, bounds=Bounds(0, upper),
                        constraints=LinearConstraint(matrix, -np.inf, self.rhs),
                        options={"time_limit": seconds})
        return linprog(self.cost, A_ub=matrix, b_ub=self.rhs, bounds=self.bounds,
                       method="highs-ipm", options={"time_limit": seconds})


def milestones(data, launch, harbor, poly_ready, shared, handoff, prestage, launch_count=1,
               cycle_overhead=0.72):
    boost = data.boost[harbor] if harbor else 1
    events = []
    boost_at = launch
    cadence = data.units["sei"][1] / boost + cycle_overhead
    for hull in range(launch_count):
        cursor = launch + hull * cadence
        for name in reversed(CHAIN):
            speed = 1 if prestage and hull == 0 and name != "sei" else boost
            start = cursor - data.units[name][1] / speed
            events.append((name, start, cursor, speed, data.units[name][0], 1))
            if speed == boost:
                boost_at = min(boost_at, start)
            cursor = start - handoff
    if poly_ready is not None:
        # Mono and Poly use the same serial hull. Poly assistance begins at delivery.
        poly_end = poly_ready - handoff
        poly_start = poly_end - data.units["poly"][1]
        mono_end = poly_start - handoff
        mono_start = mono_end - data.units["mono"][1]
        events.extend([
            ("mono", mono_start, mono_end, 1, "air-factory", 1),
            ("poly", poly_start, poly_end, 1, "additive-reconstructor", 1),
        ])
        if not shared:
            events = [(name, start, end, rate, block, 2 if name == "minke" else count)
                      for name, start, end, rate, block, count in events]
        else:
            if any(poly_start < end and start < poly_end for name, start, end, *_ in events if name == "minke"):
                return None, None
    return events, boost_at


def accumulate(target, column, value):
    target[column] = target.get(column, 0) + value


def installed_seconds(times, left, right, delay):
    """Integrate installed counts over [left-delay, right-delay), by snapshot."""
    start = round(left - delay, 6)
    end = round(right - delay, 6)
    index = max(0, bisect_right(times, start) - 1)
    while start < end:
        stop = min(end, times[index + 1])
        yield index, stop - start
        start = stop
        index += 1


def latest_build_start(finish, work, helper_ready, helper_rate):
    """Backfill one continuous job, with assistance only after delivery."""
    assisted = 0
    if helper_ready is not None:
        assisted = min(max(0, finish - helper_ready), work / (1 + helper_rate))
    return finish - work + assisted * helper_rate


def solve_at(data, *, launch, mode, harbor, step, poly_ready=None,
             assist=1, shared=False, prestage=False, sustained=True, banks=24,
             bank_deadlines=(), industry_boost=None, utilization=1,
             opening_copper_cap=None, profile=None, replay_gates=False,
             whole_lanes=False, whole_banks=False, minimize_copper=False,
             minimize_peak_return=None, extra_deliveries=(), receipt=False, launch_count=1, solver_seconds=45):
    profile = profile or {}
    progressive = profile.get("progressive", False)
    prefix = profile.get("native_prefix", {})
    start_second = prefix.get("second", 0)
    opening_stock = prefix.get("stock", data.stock)
    # A replay can reclaim the map's starting generator before this snapshot.
    prior_power = prefix.get("prior_power", data.start_power)
    prebuilt = dict.fromkeys(prefix.get("installed", ()), 1)
    prebuilt.update(prefix.get("counts", {}))
    warming = prefix.get("warming_until", {})
    delay = profile.get("commissioning_seconds", {}) | prefix.get("commissioning_seconds", {})
    gates = profile.get("replay_ready_seconds", {}) if replay_gates else {}
    industry_dome_at = profile.get("industry_dome_seconds")
    shared_dome_at = profile.get("shared_dome_seconds")
    ramps = profile.get("replay_installed_ceiling", {}) if replay_gates else {}
    if replay_gates:
        industry_dome_at = profile.get("replay_industry_dome_seconds", industry_dome_at)
    export_delay = profile.get("release_seconds", 0)
    cycle_overhead = profile.get("cycle_overhead_seconds", 0.72)
    handoff = 0 if mode != "delivery" else 0.75
    first_launch = launch
    events, boost_at = milestones(data, launch - export_delay, harbor, poly_ready, shared, handoff,
                                 prestage, launch_count, cycle_overhead)
    if events is None or min(start for _, start, *_ in events) <= start_second:
        return False, None
    if any(deadline > launch for deadline in bank_deadlines):
        return False, None
    if industry_boost is not None and industry_boost >= launch:
        return False, None
    if industry_dome_at is not None and industry_dome_at >= launch:
        return False, None
    if poly_ready is not None and poly_ready >= launch:
        return False, None
    if shared_dome_at is not None:
        boost_at = min(boost_at, shared_dome_at)
    if launch_count > 1:
        launch = round(max(end for _, _, end, *_ in events) + export_delay, 6)
    parts = sites(data, mode, harbor)
    helper_rate = data.rules[4] / data.rules[3] * assist if poly_ready is not None else 0
    t4 = data.units["sei"][0]
    continuous_t4 = profile.get("continuous_t4", False)
    if continuous_t4:
        # Include the harbor fittings in the uninterrupted job.
        finish_t4 = round(events[0][1] - delay.get(t4, 0), 6)
        start_t4 = latest_build_start(finish_t4, parts[t4].work, poly_ready, helper_rate)
        if start_t4 < start_second:
            return False, None
    crucibles = profile.get("crucible_packages", {})
    if crucibles:
        del parts["silicon-crucible"]
        del parts["silicon-crucible:hot"]
    for name, package in crucibles.items():
        _, _, boost, power, _ = data.blocks["silicon-crucible"]
        factor = 1 + min(1, 0.15 * package["heat"])
        flow = {item: amount * factor for item, amount in data.craft["silicon-crucible"].items()}
        flow["silicon"] *= factor
        throughput = min(1, package["output_per_second"] / flow["silicon"])
        flow = {item: amount * throughput for item, amount in flow.items()}
        # Charge full machine power, even when the return belt throttles output.
        flow["power"] = -power
        parts[name] = Site(name, "silicon-crucible", package["work_seconds"],
                           package["bill"], boost, (flow,), ("heat", package["heat"]))
    lanes = profile.get("copper_lanes", {})
    retire_sites = profile.get("retire_sites", {})
    if lanes:
        parts = {name: site for name, site in parts.items() if site.footprint[:1] != ("copper",)}
        tile_rate, wet_factor, _ = data.drills["mechanical-drill", "copper"]
        dry_rate = tile_rate * 4
        for name, lane in lanes.items():
            delay[name] = lane.get("delivery_seconds", 0)
            if "bill" in lane:
                parts[name] = Site(name, "mechanical-drill", lane["work_seconds"], lane["bill"],
                                   False, ({"copper": lane["output_per_second"]},))
                continue
            bill = defaultdict(float)
            work = 0
            for block, count in lane["blocks"].items():
                duration, _, _, _, cost = data.blocks[block]
                work += count * full_site_work(duration)
                for item, quantity in cost.items():
                    bill[item] += count * quantity
            for item, quantity in lane.get("fittings_bill", {}).items():
                bill[item] += quantity
            work += lane.get("fittings_work_seconds", 0)
            output = dry_rate * (lane["blocks"].get("mechanical-drill", 0)
                                 + lane.get("wet_drills", 0) * (wet_factor - 1))
            parts[name] = Site(name, "mechanical-drill", work, dict(bill), False,
                               ({"copper": output},))
    silicon_modules = dict(profile.get("silicon_modules", {}))
    mineral_modules = dict(profile.get("mineral_modules", {}))
    minerals = {module["item"] for module in mineral_modules.values()}
    if minerals:
        parts = {name: site for name, site in parts.items() if not site.footprint or site.footprint[0] not in minerals}
    production_modules = silicon_modules | mineral_modules
    pinned_starts = profile.get("module_starts", {})
    # Explicit starts use whole-kit construction, including all fittings.
    timed_modules = set(production_modules) | (pinned_starts.keys() & (crucibles.keys() | lanes.keys()))
    module_interval = profile.get("module_purchase_interval", 10)
    if silicon_modules:
        del parts["silicon-smelter"]
    for name, module in production_modules.items():
        item = module.get("item", "silicon")
        power = module.get("generation", 0) - module["power"]
        parts[name] = Site(name, module.get("block", "silicon-smelter"), module["work_seconds"], module["bill"],
                           False, ({item: module["output_per_second"], "power": power},))
        delay[name] = module["delivery_seconds"]
    for name in profile.get("omit_sites", []):
        del parts[name]
        silicon_modules.pop(name, None)
        production_modules.pop(name, None)
        timed_modules.discard(name)
    small_smelters = ({name: module["bank_smelters"] for name, module in silicon_modules.items()}
                      if silicon_modules else {"silicon-smelter": 1})
    bank_outputs = {name for name, module in silicon_modules.items()
                    if module.get("bank_output", small_smelters[name])}
    project = "industry-projector"
    if industry_boost is not None:
        base = sites(data, mode, "overdrive-projector")["overdrive-projector"]
        parts[project] = Site(project, base.block, base.work, base.bill, base.boost, ())
    industry_dome = "industry-dome"
    if industry_dome_at is not None:
        base = sites(data, mode, "overdrive-dome")["overdrive-dome"]
        parts[industry_dome] = Site(industry_dome, base.block, base.work, base.bill, base.boost, ())
    resources = sorted(set(opening_stock) | set().union(*(site.bill for site in parts.values())) |
                       {name for site in parts.values() for flow in site.flows for name in flow} |
                       {name for _, _, bill, liquids in data.units.values() for name in bill | liquids} |
                       {"phase-fabric", "silicon", *data.mine, *(item for item, _, _ in extra_deliveries)})
    resources.remove("power")
    copper_until, copper_rate = opening_copper_cap or (0.0, 0.0)
    copper_until = round(copper_until, 6)
    if any(second < start_second or second >= launch for second in pinned_starts.values()):
        return False, None
    times = {start_second, first_launch, launch, *(float(t) for t in np.arange(step, launch, step))}
    times.update(x for _, start, end, *_ in events for x in (start, end))
    times.update(start - delay[block] for _, start, _, _, block, _ in events if block in delay)
    times.add(boost_at)
    if continuous_t4:
        # Keep the exact start for billing even when the grid rounds to microseconds.
        times.update((floor(start_t4 * 1e6) / 1e6, finish_t4))
    if poly_ready is not None:
        times.add(poly_ready)
    if copper_until:
        times.add(copper_until)
    times.update(bank_deadlines)
    times.update(gates.values())
    times.update(second for ramp in ramps.values() for second, _ in ramp)
    times.update(pinned_starts.values())
    times.update(retire_sites.values())
    times.update(second for _, second, _ in extra_deliveries)
    if industry_boost is not None:
        times.add(industry_boost)
    if industry_dome_at is not None:
        times.add(industry_dome_at)
    times = sorted(round(t, 6) for t in times if start_second <= t <= launch)
    times = sorted(set(times))
    program = Program()
    peak_return = program.var(cost=1) if minimize_peak_return else None
    owned = {name: program.var(upper=count) for name, count in prebuilt.items()}
    for name, column in owned.items():
        program.le({column: -1}, -prebuilt[name])
    stock, activity = {}, {}
    installations = [owned]
    booked_work = defaultdict(dict)
    booked_bills = defaultdict(lambda: defaultdict(dict))
    completed_modules = defaultdict(list)
    ordered_modules = defaultdict(list)
    module_orders = []
    extra_orders = []
    required = defaultdict(int)
    harbor_rate = data.boost[harbor] if harbor else 1
    optimize_cost = (receipt and not minimize_peak_return and not extra_deliveries
                     and (minimize_copper or not (whole_lanes or whole_banks)))
    zone = dict(data.zone[harbor])
    if "harbor_boosted_oil_tiles" in profile:
        zone["oil"] = profile["harbor_boosted_oil_tiles"]
    industry_zone = dict(zone, oil=profile.get("industry_boosted_oil_tiles", 0))
    industry_sites = set(profile.get("industry_dome_sites", ("phase-weaver", "plastanium-compressor", "oil")))
    shared_sites = set(profile.get("shared_dome_sites", ("plastanium-compressor", "cryofluid-mixer", "oil")))
    projector_sites = set(profile.get("industry_projector_sites", ("phase-weaver", "plastanium-compressor")))
    boosters = []
    if harbor:
        boosters.append((harbor, boost_at))
    if industry_boost is not None:
        boosters.append((project, industry_boost))
    if industry_dome_at is not None:
        boosters.append((industry_dome, industry_dome_at))

    def booster_draw(draw, second, duration):
        for name, online in boosters:
            if second + 1e-5 >= online:
                block = parts[name].block
                draw["power"] += duration * data.blocks[block][3]
                for item, amount in booster_fuel(block).items():
                    draw[item] += duration * amount

    def rate_at(site, second):
        if site.name in retire_sites and second + 1e-5 >= retire_sites[site.name]:
            return 0
        rate = harbor_rate if site.boost and second + 1e-5 >= boost_at else 1
        projected = industry_boost is not None and second >= industry_boost and site.name in projector_sites
        if not profile:
            return max(rate, data.boost["overdrive-projector"]) if projected else rate
        resource = site.footprint[0] if site.footprint else None
        if industry_dome_at is not None and second >= industry_dome_at and (
            site.name in industry_sites or resource in industry_sites
        ):
            return data.boost["overdrive-dome"]
        if shared_dome_at is not None and second + 1e-5 >= boost_at and (
            site.name in shared_sites or resource in shared_sites
        ):
            return harbor_rate
        if projected:
            return data.boost["overdrive-projector"]
        return 1

    def ready(site, second, interval):
        if second < gates.get(site, 0):
            return None
        if not delay.get(site):
            return installations[interval].get(site)
        index = bisect_right(times, round(second - delay[site], 6), hi=interval + 1) - 1
        if site in prebuilt:
            index = max(index, 0)
        return installations[index].get(site) if index >= 0 else None

    for interval, (left, right) in enumerate(zip(times, times[1:])):
        dt = right - left
        helper = helper_rate if poly_ready is not None and left >= poly_ready - 1e-5 else 0
        new, delivered, operational = {}, {}, {}
        bills, flows, footprint = booked_bills[interval], defaultdict(dict), defaultdict(dict)
        boosted_footprint = defaultdict(dict)
        work = booked_work[interval]
        for name, site in parts.items():
            limit = 24 if name == "silicon-smelter" else None
            if name in crucibles or name in production_modules:
                limit = 1
            if name in ramps:
                ceiling = max((count for second, count in ramps[name] if second <= right), default=0)
                limit = ceiling if limit is None else min(limit, ceiling)
            if not site.flows:
                limit = 2 if name == "additive-reconstructor" and poly_ready is not None and not shared else 1
            if name in lanes:
                limit = int(not whole_lanes or right % 10 < 1e-5)
            cost = site.bill.get("copper", 0) + site.work * 1e-5 if minimize_copper else site.work
            if name in timed_modules:
                finish = left + site.work
                pinned = pinned_starts.get(name)
                eligible = left == pinned if pinned is not None else not whole_banks or left % module_interval < 1e-5
                can_start = finish <= launch and eligible
                integer = whole_banks and can_start and pinned is None
                new[name] = program.var(cost if optimize_cost else 0, int(can_start), integer=integer)
                if pinned == left:
                    program.le({new[name]: -1}, -1)
                if can_start:
                    prerequisites = production_modules.get(name, {}).get("requires", ())
                    if name in lanes and "requires" in lanes[name]:
                        prerequisites = (lanes[name]["requires"],)
                    if prerequisites:
                        ordered_modules[name].append(new[name])
                    for parent in prerequisites:
                        preceding = installations[interval].get(parent)
                        prerequisite = dict.fromkeys(ordered_modules[name], 1)
                        if preceding is not None:
                            prerequisite[preceding] = -1
                        program.le(prerequisite, 0)
                    end_slot = bisect_right(times, finish - 1e-6, lo=interval + 1) - 1
                    end_slot = max(interval, end_slot)
                    completed_modules[end_slot, name].append(new[name])
                    available_at = round(times[end_slot + 1] + delay.get(name, 0), 6)
                    ready_index = bisect_left(times, available_at)
                    module_orders.append((name, left, finish,
                                          times[ready_index] if ready_index < len(times) else None, new[name]))
                    for slot in range(interval, end_slot + 1):
                        duration = min(finish, times[slot + 1]) - times[slot]
                        booked_work[slot][new[name]] = duration
                        if progressive:
                            for item, amount in site.bill.items():
                                booked_bills[slot][item][new[name]] = amount * duration / site.work
                deliveries = completed_modules[interval, name]
            else:
                new[name] = program.var(cost if optimize_cost else 0, limit, integer=whole_lanes and name in lanes)
                work[new[name]] = site.work
                deliveries = (new[name],)
                if continuous_t4 and name == t4 and start_t4 < right <= finish_t4:
                    # A fractional payment cannot operate the reconstructor.
                    progress = (right - max(left, start_t4)) * (1 + helper) / site.work
                    program.le({new[name]: -1}, -progress)
            if name in lanes:
                limit = 1
            delivered[name] = program.var(upper=limit)
            recurrence = {delivered[name]: 1, **dict.fromkeys(deliveries, -1)}
            if name in owned:
                recurrence[owned[name]] = -1
            program.le(recurrence, 0)
            program.le({column: -amount for column, amount in recurrence.items()}, 0)
            if not progressive or name not in timed_modules:
                for item, amount in site.bill.items():
                    bills[item][new[name]] = amount
            if site.footprint:
                resource, amount = site.footprint
                footprint[resource][delivered[name]] = amount
            if site.flows:
                operational[name] = [program.var() for _ in site.flows]
                max_rate = rate_at(site, left)
                capacity = {column: 1 for column in operational[name]}
                available = ready(name, left, interval) if mode == "delivery" else delivered[name]
                if progressive and delay.get(name) and left >= gates.get(name, 0):
                    # A commissioning delay can expire inside this interval.
                    # Snapshot zero includes paid machines still warming up.
                    weighted = {}
                    for idx, duration in installed_seconds(times, left, right, delay[name]):
                        column = installations[idx].get(name)
                        if column is not None:
                            weighted[column] = -duration / dt
                    available = program.var()
                    lost = sum(max(0, min(right, end) - left) for end in warming.get(name, ()))
                    program.le({**weighted, available: 1}, -lost / dt)
                if available is not None:
                    add_capacity(program, capacity, site, available, dt * utilization,
                                 max_rate, mode, boosted_footprint, legacy_silicon=not profile)
                program.le(capacity, 0)
                for column, flow in zip(operational[name], site.flows):
                    for item, amount in flow.items():
                        accumulate(flows[item], column, amount)
        for name, lane in lanes.items():
            if name not in delivered:
                continue
            if parent := lane.get("requires"):
                program.le({delivered[name]: 1, delivered[parent]: -1}, 0)
                continue
            outlets = (child for child, spec in lanes.items()
                       if child == name or spec.get("requires") == name)
            output = {column: flows["copper"][column] for child in outlets
                      for column in operational.get(child, ())}
            available = ready(name, left, interval)
            if available is not None:
                output[available] = -dt * lane["belt_rate"]
            program.le(output, 0)
        # These startup alternatives share a footprint.
        if crucibles:
            program.le({delivered[name]: 1 for name in crucibles if name in delivered}, 1)
        if silicon_modules:
            program.le({column: flows["silicon"][column] for name in bank_outputs for column in operational[name]},
                       profile["bank_output_per_second"] * dt)
        for item, amount in data.mine.items():
            if data.deposits.get(item, 0) > 0:
                manual = program.var()
                work[manual] = 1
                flows[item][manual] = amount
        program.le(work, dt * (1 + helper))
        for name, module in production_modules.items():
            for resource, quantity in module.get("ore_tiles", {}).items():
                footprint[resource][delivered[name]] = quantity
        for resource, row in footprint.items():
            program.le(row, data.deposits[resource])
        boost_zone = industry_zone if industry_dome_at is not None and left >= industry_dome_at else zone
        for resource, row in boosted_footprint.items():
            program.le(row, boost_zone.get(resource, 0))
        input_draw, fixed_draw = defaultdict(float), defaultdict(float)
        for unit, start, end, speed, block, count in events:
            if abs(start - left) < 1e-5:
                for item, amount in data.units[unit][2].items():
                    input_draw[item] += amount
                if unit == "sei" and start == events[0][1]:
                    input_draw["phase-fabric"] += profile.get("harbor_feed_phase", 0)
            if start < right - 1e-5 and end > left + 1e-5:
                required[block] = max(required[block], count)
                fixed_draw["power"] += dt * speed * data.blocks[block][3]
                for item, amount in data.units[unit][3].items():
                    fixed_draw[item] += dt * speed * amount
        for name, online in boosters:
            if left + 1e-5 >= online:
                required[name] = 1
        booster_draw(fixed_draw, left, dt)
        for block, count in required.items():
            available = ready(block, left, interval)
            if available is not None:
                program.le({available: -1}, -count)
            else:
                return False, None
        extra_credit = {}
        for item, second, rate in extra_deliveries:
            if left >= second:
                external = program.var(cost=1, upper=rate * dt)
                extra_credit[item] = external
                extra_orders.append((item, left, right, external))
        for resource in resources:
            current = program.var(upper=0 if mode == "delivery" and resource in LIQUIDS else None)
            balance = {current: 1, **bills[resource]}
            if resource in stock:
                balance[stock[resource]] = -1
            initial = opening_stock.get(resource, 0) if left == start_second else 0
            due = input_draw[resource] + fixed_draw[resource]
            for column, amount in flows[resource].items():
                accumulate(balance, column, -amount)
            # External deliveries arrive by the interval end, separate from
            # modeled production, mining caps and build-start stock.
            if resource in extra_credit:
                balance[extra_credit[resource]] = -1
            program.le(balance, initial - due)
            if progressive and resource in extra_credit:
                # External deliveries still arrive only at the interval end.
                program.le({extra_credit[resource]: 1, current: -1}, 0)
            upfront = mode == "delivery" and not progressive
            if upfront or input_draw[resource]:
                prepay = dict(bills[resource]) if upfront else {}
                if resource in stock:
                    prepay[stock[resource]] = -1
                program.le(prepay, initial - input_draw[resource])
            stock[resource] = current
        program.le({column: -amount for column, amount in flows["power"].items()},
                   prior_power * dt - fixed_draw["power"])
        if right <= copper_until:
            program.le({column: amount for column, amount in flows["copper"].items() if amount > 0},
                       copper_rate * dt)
        if peak_return is not None:
            return_flow = {column: amount for column, amount in flows[minimize_peak_return].items() if amount > 0}
            program.le({**return_flow, peak_return: -dt}, 0)
        owned = delivered
        installations.append(owned)
        for deadline, count in zip(bank_deadlines, (12, 24)):
            if right == deadline:
                counts = {column: -quantity for name, quantity in small_smelters.items()
                          if (column := ready(name, right, interval + 1)) is not None}
                program.le(counts, -count)
        activity[right] = (owned, stock.copy(), flows)
    first_index = bisect_left(times, first_launch)
    program.le({column: -quantity for name, quantity in small_smelters.items()
                if (column := ready(name, first_launch, first_index)) is not None}, -banks)
    # This is an independent operating point. It cannot use the launch stockpile.
    if sustained:
        flow_rates = defaultdict(dict)
        boosted_footprint = defaultdict(dict)
        bank_rates = {}
        for name, site in parts.items():
            if not site.flows:
                continue
            available = ready(name, launch, len(times) - 1)
            if available is None:
                continue
            active = [program.var() for _ in site.flows]
            rate = rate_at(site, launch)
            capacity = dict.fromkeys(active, 1)
            add_capacity(program, capacity, site, available, utilization, rate, mode, boosted_footprint,
                         legacy_silicon=not profile)
            program.le(capacity, 0)
            for column, flow in zip(active, site.flows):
                for item, amount in flow.items():
                    accumulate(flow_rates[item], column, amount)
                if name in bank_outputs:
                    bank_rates[column] = flow["silicon"]
        if silicon_modules:
            program.le(bank_rates, profile["bank_output_per_second"])
        for resource, row in boosted_footprint.items():
            program.le(row, (industry_zone if industry_dome_at is not None else zone).get(resource, 0))
        cadence = data.units["sei"][1] / harbor_rate + cycle_overhead
        demand = defaultdict(float)
        booster_draw(demand, launch, 1)
        for unit in CHAIN:
            block, seconds, bill, liquids = data.units[unit]
            demand["power"] += data.blocks[block][3] * seconds / cadence
            for item, amount in bill.items():
                demand[item] += amount / cadence
            for item, amount in liquids.items():
                demand[item] += amount * seconds / cadence
        for resource in [*resources, "power"]:
            program.le({column: -amount for column, amount in flow_rates[resource].items()},
                       (prior_power if resource == "power" else 0) - demand[resource])
        if peak_return is not None:
            return_flow = {column: amount for column, amount in flow_rates[minimize_peak_return].items()
                           if amount > 0}
            program.le({**return_flow, peak_return: -1}, 0)
    answer = program.solve(solver_seconds)
    if answer.status == 1:
        raise SolverLimit(answer.message)
    if answer.status not in (0, 2):
        raise RuntimeError(answer.message)
    if not answer.success or not receipt:
        return answer.success, None
    paid = defaultdict(float)
    final_owned = activity[launch][0]
    build_work = 0
    for name, part in parts.items():
        count = answer.x[final_owned[name]] - prebuilt.get(name, 0)
        build_work += part.work * count
        for item, amount in part.bill.items():
            paid[item] += count * amount
    peak = (minimize_peak_return, answer.x[peak_return]) if peak_return is not None else None
    return True, (answer.x, build_work, activity, events, paid, module_orders, peak, extra_orders)


def add_capacity(program, row, site, available, seconds, max_rate, mode, boosted_footprint,
                 legacy_silicon=True):
    if legacy_silicon and mode == "delivery" and site.name == "silicon-smelter":
        seconds *= 26.2 / 36
    if mode != "ideal" and site.footprint and max_rate > 1:
        resource, amount = site.footprint
        covered = program.var()
        program.le({covered: 1, available: -1}, 0)
        boosted_footprint[resource][covered] = amount
        row[covered] = -seconds * (max_rate - 1)
        max_rate = 1
    row[available] = -seconds * max_rate


def booster_fuel(harbor):
    # Native useTime: projector 400 ticks, dome 300 ticks.
    if harbor == "overdrive-dome":
        return {"phase-fabric": 0.2, "silicon": 0.2}
    if harbor == "overdrive-projector":
        return {"phase-fabric": 0.15}
    return {}


def minimum(data, low, high, **options):
    # The exact event cuts differ between deadlines. Grid convergence matters,
    # especially for the conservative start-of-slot delivery mode.
    while high - low > 1:
        mid = (low + high) // 2
        if solve_at(data, launch=mid, **options)[0]:
            high = mid
        else:
            low = mid
    ok, witness = solve_at(data, launch=high, receipt=True, **options)
    return high, witness if ok else None


def print_witness(witness):
    values, work, activity, events, paid, module_orders, peak, extra_orders = witness
    print(f"gamma-equivalent-build-work\t{work:.2f}s")
    print("construction-paid\t" + ",".join(f"{item}={amount:.1f}" for item, amount in sorted(paid.items())))
    if peak is not None:
        print(f"minimum-peak-return\t{peak[0]}\t{peak[1]:.3f}/s")
    extra = defaultdict(list)
    for item, left, right, column in extra_orders:
        if values[column] > 1e-5:
            extra[item].append((left, right, values[column]))
    for item, deliveries in sorted(extra.items()):
        print(f"external-delivery\t{item}\t{sum(row[2] for row in deliveries):.3f}"
              f"\t{deliveries[0][1]:.2f}\t{deliveries[-1][1]:.2f}")
        for left, right, quantity in deliveries:
            print(f"external-interval\t{item}\t{left:.2f}\t{right:.2f}\t{quantity:.3f}")
    for name, start, finish, available, column in module_orders:
        if values[column] >= 0.001:
            ready_at = f"{available:.2f}" if available is not None else "-"
            print(f"module-order\t{name}\t{values[column]:.3f}\t{start:.2f}\t{finish:.2f}\t{ready_at}")
    for unit, start, end, *_ in sorted(events, key=lambda row: row[1]):
        print(f"unit\t{unit}\t{start:.2f}\t{end:.2f}")
    previous = defaultdict(float)
    production = defaultdict(float)
    watch = ("copper", "lead", "titanium", "thorium", "silicon", "phase-fabric", "plastanium", "surge-alloy")
    launch = max(activity)
    for second, (owned, stock, flows) in activity.items():
        for item in watch:
            production[item] += sum(values[index] * rate for index, rate in flows[item].items() if rate > 0)
        if second % 30 and second != launch:
            continue
        quantities = {name: values[column] for name, column in owned.items() if values[column] >= 0.05}
        added = [f"{name}={count - previous[name]:.1f}" for name, count in quantities.items()
                 if count - previous[name] >= 0.05]
        print(f"built\t{second:.2f}\t{','.join(added)}")
        previous.update(quantities)
        balance = ",".join(f"{item}={max(0, values[stock[item]]):.0f}/{production[item]:.0f}" for item in watch)
        print(f"stock/produced\t{second:.2f}\t{balance}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inputs", type=Path)
    parser.add_argument("--mode", choices=("ideal", "terrain", "delivery"), default="ideal")
    parser.add_argument("--harbor", choices=("none", "overdrive-projector", "overdrive-dome"), default="overdrive-dome")
    parser.add_argument("--step", type=int, default=10)
    parser.add_argument("--solver-seconds", type=float, default=45, help="HiGHS time limit per solve")
    parser.add_argument("--window", type=int, nargs=2, default=(45, 600))
    parser.add_argument("--deadline", type=int)
    parser.add_argument("--poly-ready", type=int, nargs="+", default=[0], help="0 compares the route without Poly")
    parser.add_argument("--assist", type=float, default=1, help="fraction of Poly's native assist work realized")
    parser.add_argument("--shared", action="store_true", help="let Mono and Risso share one additive reconstructor")
    parser.add_argument("--prestage", action="store_true", help="produce the first Bryde without a harbor boost")
    parser.add_argument("--banks", type=int, default=24, choices=range(25), metavar="0..24",
                        help="small smelters required by launch")
    parser.add_argument("--bank-deadlines", type=int, nargs=2, default=(), metavar=("FIRST_12", "ALL_24"))
    parser.add_argument("--industry-boost", type=int, help="activation time of a fueled projector for industry_projector_sites (default phase and plastics)")
    parser.add_argument("--utilization", type=float, default=1, help="sensitivity multiplier, normally 1 for supplied machines")
    parser.add_argument("--opening-copper-cap", type=float, nargs=2, metavar=("SECONDS", "COPPER_PER_S"),
                        help="limit total copper deliveries, including player mining, for the opening")
    objective = parser.add_mutually_exclusive_group()
    objective.add_argument("--first-only", action="store_true")
    objective.add_argument("--launch-count", type=int, choices=range(2, 11), metavar="2..10",
                           help="fund this many launches at full cadence, starting at the given deadline")
    parser.add_argument("--sustain-after-launches", action="store_true",
                        help="also require installed production to replenish the specified hull chain indefinitely")
    parser.add_argument("--fish-profile", type=Path, help="north-harbor commissioning and coverage TOML")
    parser.add_argument("--native-prefix", type=Path, help="resume at a measured inventory and installed sites")
    parser.add_argument("--copper-plan", type=Path, help="copper return packages TOML")
    parser.add_argument("--crucible-plan", type=Path, help="complete silicon crucible packages TOML")
    parser.add_argument("--silicon-plan", type=Path, help="complete small-smelter bank packages TOML")
    parser.add_argument("--mineral-plan", type=Path, help="mineral packages replacing generic drills for their outputs")
    parser.add_argument("--omit-site", action="append", default=[], help="exclude a production alternative for comparison")
    parser.add_argument("--replay-gates", action="store_true", help="also impose the profile's observed route readiness")
    parser.add_argument("--whole-copper-lanes", action="store_true", help="complete whole copper groups on 10-second boundaries")
    parser.add_argument("--whole-silicon-banks", action="store_true", help="schedule indivisible, fully funded silicon banks")
    parser.add_argument("--module-start", nargs=2, action="append", default=[], metavar=("MODULE", "SECOND"),
                        help="require one complete production package at this purchase time")
    budget = parser.add_mutually_exclusive_group()
    budget.add_argument("--minimize-copper", action="store_true", help="choose the least construction copper at a fixed deadline")
    budget.add_argument("--minimize-peak-return", metavar="ITEM",
                        help="minimize the largest interval-averaged delivery rate for this item")
    budget.add_argument("--extra-delivery", nargs=3, action="append", default=[], metavar=("ITEM", "START", "RATE"),
                        help="test minimum external core deliveries with this start and items/s ceiling")
    parser.add_argument("--timeline", action="store_true")
    args = parser.parse_args()
    if args.minimize_copper and args.deadline is None:
        parser.error("--minimize-copper requires --deadline")
    if args.minimize_peak_return and args.deadline is None:
        parser.error("--minimize-peak-return requires --deadline")
    if args.extra_delivery and (args.deadline is None or not (args.first_only or args.launch_count)):
        parser.error("--extra-delivery requires a fixed deadline and a finite launch objective")
    if args.fish_profile and args.mode != "delivery":
        parser.error("the Fish commissioning profile requires delivery mode")
    if args.replay_gates and not args.fish_profile:
        parser.error("replay gates require a Fish profile")
    profile = tomllib.loads(args.fish_profile.read_text()) if args.fish_profile else None
    if args.copper_plan or args.crucible_plan or args.silicon_plan or args.mineral_plan or args.omit_site:
        if not profile:
            parser.error("copper packages and production comparisons require a Fish profile")
        if args.copper_plan:
            profile["copper_lanes"] = tomllib.loads(args.copper_plan.read_text())["copper_lanes"]
        if args.crucible_plan:
            profile["crucible_packages"] = tomllib.loads(args.crucible_plan.read_text())["crucible_packages"]
        if args.silicon_plan:
            profile.update(tomllib.loads(args.silicon_plan.read_text()))
        if args.mineral_plan:
            profile["mineral_modules"] = tomllib.loads(args.mineral_plan.read_text())["mineral_modules"]
        profile["omit_sites"] = args.omit_site
    if args.whole_copper_lanes and not args.copper_plan:
        parser.error("whole copper lanes require a copper plan")
    if args.whole_silicon_banks and not args.silicon_plan:
        parser.error("whole banks require a silicon plan")
    if args.native_prefix:
        if profile is None:
            parser.error("a native prefix requires a Fish profile")
        profile["native_prefix"] = tomllib.loads(args.native_prefix.read_text())
    catalog = profile or {}
    modules = (catalog.get("silicon_modules", {}) | catalog.get("crucible_packages", {})
               | catalog.get("copper_lanes", {}) | catalog.get("mineral_modules", {}))
    prebuilt = catalog.get("native_prefix", {}).get("installed", [])
    if any(name not in modules or name in args.omit_site for name in prebuilt):
        parser.error("native prefix sites must be present in the selected catalogs")
    for name, second in args.module_start:
        if name not in modules or name in args.omit_site or name in prebuilt or not second.isdecimal():
            parser.error("module start needs an included production package and integer game seconds")
        profile.setdefault("module_starts", {})[name] = int(second)
    if profile:
        args.opening_copper_cap = args.opening_copper_cap or profile.get("opening_copper_cap")
        if "shared_dome_seconds" in profile and args.harbor != "overdrive-dome":
            parser.error("shared industrial coverage requires a harbor dome")
    if args.step <= 0 or not 0 <= args.assist <= 1:
        parser.error("step must be positive and assist must be in [0, 1]")
    if not isfinite(args.solver_seconds) or args.solver_seconds <= 0:
        parser.error("--solver-seconds must be positive and finite")
    if args.bank_deadlines and not 0 < args.bank_deadlines[0] < args.bank_deadlines[1]:
        parser.error("bank deadlines must be positive and increasing")
    if args.industry_boost is not None and args.industry_boost <= 0:
        parser.error("industry boost time must be positive")
    if not 0 < args.utilization <= 1:
        parser.error("utilization must be in (0, 1]")
    if args.opening_copper_cap and not all(isfinite(value) and value > 0 for value in args.opening_copper_cap):
        parser.error("opening copper cap duration and rate must be positive and finite")
    data = Inputs(args.inputs)
    counts = catalog.get("native_prefix", {}).get("counts", {})
    if counts:
        available = sites(data, args.mode, args.harbor)
        for name, count in counts.items():
            if (name not in available or name in args.omit_site or not available[name].flows
                    or not isinstance(count, int) or count <= 0):
                parser.error(f"invalid native production count for {name}")
    items = set(data.stock) | {item for *_, bill in data.blocks.values() for item in bill}
    extra_deliveries = {}
    for item, second, rate in args.extra_delivery:
        try:
            start, capacity = int(second), float(rate)
        except ValueError:
            parser.error("--extra-delivery needs an integer start and a numeric rate")
        if item not in items or item in extra_deliveries or start < 0 or not isfinite(capacity) or capacity <= 0:
            parser.error("--extra-delivery needs a distinct core item, a nonnegative start and a positive finite rate")
        extra_deliveries[item] = (item, start, capacity)
    if args.minimize_peak_return and (args.minimize_peak_return == "heat"
                                      or args.minimize_peak_return not in data.deposits):
        parser.error("--minimize-peak-return requires a delivered raw map resource")
    if args.sustain_after_launches and (not args.launch_count or args.extra_delivery):
        parser.error("--sustain-after-launches requires --launch-count and an unaided economy")
    settings = dict(mode=args.mode, harbor=None if args.harbor == "none" else args.harbor,
                    step=args.step, assist=args.assist, shared=args.shared, prestage=args.prestage,
                    banks=args.banks, sustained=args.sustain_after_launches or not (args.first_only or args.launch_count),
                    launch_count=args.launch_count or 1, bank_deadlines=args.bank_deadlines,
                    industry_boost=args.industry_boost, utilization=args.utilization,
                    opening_copper_cap=args.opening_copper_cap, profile=profile, replay_gates=args.replay_gates,
                    whole_lanes=args.whole_copper_lanes, whole_banks=args.whole_silicon_banks,
                    minimize_copper=args.minimize_copper, minimize_peak_return=args.minimize_peak_return,
                    extra_deliveries=tuple(extra_deliveries.values()),
                    solver_seconds=args.solver_seconds)
    for poly in args.poly_ready:
        options = dict(settings, poly_ready=poly or None)
        if args.deadline is None:
            second, witness = minimum(data, *args.window, **options)
        else:
            second = args.deadline
            _, witness = solve_at(data, launch=second, receipt=True, **options)
        outcome = f"{second}s" if witness else f"infeasible at {second}s"
        print(f"{args.mode}\t{args.harbor}\tpoly={poly or 'none'}\t{outcome}", flush=True)
        if (args.timeline or args.extra_delivery) and witness:
            print_witness(witness)


if __name__ == "__main__":
    try:
        main()
    except SolverLimit as error:
        print(f"solver limit: {error}", file=sys.stderr)
        raise SystemExit(SOLVER_LIMIT_EXIT)
