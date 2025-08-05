#!/usr/bin/env python3
"""
Script to check validation messages in TaskConstants against resource files
"""

import re
import os

def extract_validation_codes(java_file):
    """Extract validation codes from TaskConstants.java"""
    validation_codes = []
    
    with open(java_file, 'r', encoding='utf-8') as f:
        content = f.read()
    
    # Find ValidationCode enum
    enum_match = re.search(r'public enum ValidationCode.*?}(?=\s*;)', content, re.DOTALL)
    if not enum_match:
        return validation_codes
    
    enum_content = enum_match.group(0)
    
    # Extract validation code entries
    pattern = r'(\w+)\s*\(\s*"([^"]+)"\s*,\s*"([^"]+)"\s*,\s*"([^"]+)"\s*\)'
    matches = re.findall(pattern, enum_content)
    
    for match in matches:
        code_name, code_value, title, msg = match
        validation_codes.append({
            'name': code_name,
            'code': code_value,
            'title': title,
            'msg': msg
        })
    
    return validation_codes

def check_messages_in_properties(validation_codes, properties_file):
    """Check if validation messages exist in properties file"""
    missing_messages = []
    
    with open(properties_file, 'r', encoding='utf-8') as f:
        content = f.read()
    
    for vc in validation_codes:
        # Check if the message key exists in properties file
        if vc['msg'] not in content:
            missing_messages.append(vc)
    
    return missing_messages

def main():
    # File paths
    java_file = "service/src/main/java/com/xdp/taskcenter/utils/TaskConstants.java"
    en_properties = "service/src/main/resources/language/message.properties"
    vi_properties = "service/src/main/resources/language/message_vi.properties"
    
    print("=== Validation Message Checker ===\n")
    
    # Extract validation codes
    print("1. Extracting validation codes from TaskConstants.java...")
    validation_codes = extract_validation_codes(java_file)
    print(f"   Found {len(validation_codes)} validation codes\n")
    
    # Check English messages
    print("2. Checking English messages...")
    missing_en = check_messages_in_properties(validation_codes, en_properties)
    print(f"   Missing {len(missing_en)} messages in English\n")
    
    # Check Vietnamese messages
    print("3. Checking Vietnamese messages...")
    missing_vi = check_messages_in_properties(validation_codes, vi_properties)
    print(f"   Missing {len(missing_vi)} messages in Vietnamese\n")
    
    # Report missing messages
    if missing_en:
        print("=== Missing English Messages ===")
        for vc in missing_en:
            print(f"  {vc['msg']}={vc['title']}")
        print()
    
    if missing_vi:
        print("=== Missing Vietnamese Messages ===")
        for vc in missing_vi:
            print(f"  {vc['msg']}={vc['title']}")
        print()
    
    # Summary
    print("=== Summary ===")
    print(f"Total validation codes: {len(validation_codes)}")
    print(f"Missing in English: {len(missing_en)}")
    print(f"Missing in Vietnamese: {len(missing_vi)}")
    
    if not missing_en and not missing_vi:
        print("\n✅ All validation messages are properly defined!")
    else:
        print("\n❌ Some validation messages are missing!")

if __name__ == "__main__":
    main() 