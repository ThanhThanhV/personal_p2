/* Legacy: da thay bang MD GenCode refId serial. Giu lai de doi chieu lich su, khong wire runtime.
package com.xdp.inv.service.support;

import com.xdp.inv.repository.custom.SystemSequenceCustomRepo;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SequenceService {

    private final SystemSequenceCustomRepo repository;

    @Transactional
    public List<String> nextSerialCodes(Long cid, String prefix, int quantity) {
        if (quantity <= 0) {
            return List.of();
        }

        long lastValue = repository.allocateRange(cid, prefix, quantity);
        long firstValue = lastValue - quantity + 1;

        List<String> serialCodes = new ArrayList<>(quantity);
        for (int index = 0; index < quantity; index++) {
            serialCodes.add(prefix + String.format("%06d", firstValue + index));
        }
        return serialCodes;
    }
}
*/
